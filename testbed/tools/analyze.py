"""Turns client.jsonl + server.jsonl into numbers, next to what the same physical input should have produced.

The reference ("oracle") applies SlashBlade's own rules to the physical press and release times: no polling, no
network, a server that never lags. Combo timings come from the registry dump in server.jsonl, not from constants here.
"""
import argparse
import json
import pathlib
import statistics as st
from collections import Counter, defaultdict

TICK = 50.0
SA_TYPES = ("Jackpot", "Success", "Super")


def load(path):
    rows = []
    for line in open(path, encoding="utf-8"):
        try:
            rows.append(json.loads(line))
        except json.JSONDecodeError:
            pass  # last line of a killed run
    return rows


def load_both(directory):
    client = load(directory / "client.jsonl")
    real = directory / "real_input.jsonl"
    if real.exists():
        client = sorted(client + load(real), key=lambda r: r["t"])
    return client, load(directory / "server.jsonl")


def short(x):
    return x.split(":", 1)[-1] if isinstance(x, str) else x


class Oracle:
    """Ground right-click chain: A, C, B, plus tap/hold classification. State changes happen on 50 ms ticks."""

    NEXT = {  # state -> (ticks before input is accepted, result)
        "combo_a1": (3, "combo_a2"), "combo_a1_end": (0, "combo_a2"),
        "combo_a2": (3, "combo_a3"), "combo_a2_end": (0, "combo_c"),
        "combo_a3": (6, "combo_a4"), "combo_a3_end": (0, "combo_b1"),
        "combo_a4": (14, "root"), "combo_c": (10, "root"),
        "combo_b1": (8, "combo_b2"), "combo_b1_end": (None, None), "combo_b_end": (None, None),
        **{f"combo_b{i}": (4, f"combo_b{i + 1}") for i in range(2, 7)}, "combo_b7": (22, "root"),
    }
    QUICK = {"combo_a1_end", "combo_a2_end", "combo_a3_end3", "combo_a4_end", "combo_c_end", "combo_b7_end", "combo_b_end3"}

    def __init__(self, defs, soul_speed):
        self.defs = defs
        self.quick = 3 + soul_speed
        self.just = 9 + min(5, 3 + soul_speed)
        self.state, self.start = "none", 0.0

    def advance(self, now):
        while self.state != "none":
            d = self.defs.get(self.state)
            if d is None:  # a Slash Art; not modelled further
                self.state = "none"
                return
            # first whole tick strictly after the timeout
            ticks = int(d["timeoutMs"] // TICK) + 1
            if now - self.start < ticks * TICK:
                return
            self.start += ticks * TICK
            self.state = short(d["nextOfTimeout"])

    def click(self, now):
        self.advance(now)
        ticks = int((now - self.start) // TICK)
        need, result = self.NEXT.get(self.state, (0, "root"))
        if need is None or ticks < need:
            return None
        self.state, self.start = ("combo_a1" if result == "root" else result), now
        return self.state

    def release(self, now, held):
        self.advance(now)
        ticks = int(held // TICK)
        if ticks <= 2:
            return None
        kind = None
        if 9 <= ticks < self.just:
            kind = "Jackpot"
        elif self.state in self.QUICK and int((now - self.start) // TICK) <= self.quick:
            kind = "Jackpot"
        elif ticks >= self.just:
            kind = "Success"
        if kind:
            self.state, self.start = "sa", now
        return kind


def split_trials(client, server):
    marks = [(r["t"], r["cond"], r["id"]) for r in client if r["e"] == "trial"]
    ends = [r["t"] for r in client if r["e"] == "trial_end"]
    rows = sorted([r for r in client if r["e"] not in ("trial", "trial_end", "cond")]
                  + [r for r in server if r["e"] not in ("stick", "combo_def", "mark")], key=lambda r: r["t"])
    out, i = [], 0
    for (t0, cond, tid), t1 in zip(marks, ends):
        while i < len(rows) and rows[i]["t"] < t0:
            i += 1
        j = i
        while j < len(rows) and rows[j]["t"] < t1:
            j += 1
        out.append((cond, tid, rows[i:j]))
        i = j
    return out


def server_clicks(rows, button="R"):
    """[(time, new combo or None)] for every click the server executed."""
    out, armed = [], False
    for r in rows:
        if r["e"] == "sclick" and r["btn"] == button:
            out.append([r["t"], None])
            armed = False
        elif r["e"] == "snext":
            armed = bool(out)
        elif r["e"] == "scombo":
            if armed and r["t"] - out[-1][0] < 20:
                out[-1][1] = short(r["combo"])
            armed = False
    return out


def oracle_run(rows, defs, soul_speed, clock="sched", button="R"):
    """clock "sched": when the finger moved. "t": when the game heard about it, up to one frame later."""
    oracle, clicks, arts, down = Oracle(defs, soul_speed), [], [], None
    for r in rows:
        if r["e"] == "phys" and r["key"] == button:
            if r["down"]:
                down = r[clock]
                clicks.append((down, oracle.click(down)))
            elif down is not None and button == "R":
                kind = oracle.release(r[clock], r[clock] - down)
                if kind:
                    arts.append(kind)
    return clicks, arts


def moves(clicks):
    return [s for _, s in clicks if s]


def rollbacks(rows):
    """Times the client's own blade state was put back to a state it had already left."""
    current, history, count = None, [], 0
    for r in rows:
        if r["e"] == "ccombo":
            new, net = short(r["combo"]), r["src"] == "net"
        elif r["e"] == "cslot":
            new, net = short(r["after"]), True
        else:
            continue
        if new != current:
            if net and any(s == new and r["t"] - t < 1200 for t, s in history):
                count += 1
            if current is not None:
                history.append((r["t"], current))
            current = new
    return count


def replays(rows):
    """Server echoes that restart the animation the client is already playing (same combo, start moved >= 2 ticks)."""
    local, count = None, 0
    for r in rows:
        if r["e"] != "ccombo":
            continue
        if r["src"] == "net" and local and r["combo"] == local[0] and r["at"] - local[1] >= 2:
            count += 1
        local = (r["combo"], r["at"])
    return count


def pose_jumps(rows):
    """Client ticks on which the move on screen did not go on by one tick, without a new input or a regular follow-up."""
    count, last, started = 0, None, False
    for r in rows:
        if r["e"] == "ccombo" and r["src"] == "local":
            started = True
        elif r["e"] == "cpose":
            now = (short(r["combo"]), r["tick"])
            if last and now[0] != "none":
                goes_on = now[0] == last[0] and now[1] == last[1] + 1
                begins = now[1] <= 2 and (started or now[0] != last[0])
                count += not (goes_on or begins)
            last, started = now, False
    return count


def longest_stall(condition):
    """How long one lost packet holds up the ones behind it, in ms. 0 where the network never does that."""
    return max([0.0] + [float(way.split(",")[1]) for way in condition["net"].split() if "," in way])


def shown_not_done(rows, stall):
    """(clicked moves the client played at once, how many of them the server never executed)."""
    latest = 700 + stall

    def moves(event, **need):
        return [r for r in rows if r["e"] == event and all(r.get(k) == v for k, v in need.items())
                and "_end" not in r["combo"] and short(r["combo"]) != "none"]

    server, used, missing = moves("scombo"), set(), 0
    # What starts right before the end of a trial is cut off on the server by the reset for the next one.
    local = [r for r in moves("ccombo", src="local") if r["t"] < rows[-1]["t"] - (latest if stall else 300)]
    for r in local:
        hit = next((i for i, q in enumerate(server) if i not in used and q["combo"] == r["combo"]
                    and -200 <= q["t"] - r["t"] <= latest), None)
        if hit is None:
            missing += 1
        else:
            used.add(hit)
    return len(local), missing


def played(rows, event):
    """The moves one side ended up playing, without the ones the client took back."""
    return [short(r["combo"]) for r in rows if r["e"] == event and "_end" not in r["combo"] and short(r["combo"]) != "none"]


def same_end(rows):
    """Both sides stopped in the same place. The server may be behind by the network delay or by a stalled tick."""
    mine = next((r for r in rows if r["e"] == "cstate"), None)
    theirs = next((r for r in rows if r["e"] == "sstate"), None)
    if not mine or not theirs or mine["using"] != theirs["using"] or mine["slot"] != theirs["slot"]:
        return False
    changes = [r for r in rows if r["e"] == "ccombo" and r["t"] <= mine["t"]]
    recent = {r["combo"] for i, r in enumerate(changes)
              if i + 1 == len(changes) or changes[i + 1]["t"] > mine["t"] - 900} | {mine.get("combo")}
    return theirs.get("combo") in recent


def analyse(directory, clock="sched", condition=None):
    client, server = load_both(directory)
    plan = json.loads((directory / "plan.json").read_text())
    soul_speed = int(plan["blade"].split(" ")[1])
    stalls = {c["name"]: longest_stall(c) for c in plan["conditions"]}
    defs = {short(r["id"]): r for r in server if r["e"] == "combo_def"}
    ticks = [r["t"] for r in server if r["e"] == "stick"]
    result = {"dir": str(directory), "trials": 0}
    spam, heavy = defaultdict(Counter), defaultdict(Counter)
    combo_c, dirs, sa, combo_b = defaultdict(Counter), defaultdict(Counter), defaultdict(Counter), Counter()
    lag, total, attack = [], Counter(), defaultdict(Counter)
    session = [r for r in server if r["e"] == "reclient"]
    robust = defaultdict(Counter)
    for cond, tid, rows in split_trials(client, server):
        if condition and cond != condition:
            continue
        kind, value, _ = tid.split("/")
        result["trials"] += 1
        clicks = server_clicks(rows)
        phys = [r for r in rows if r["e"] == "phys" and r["key"] == "R" and r["down"]]
        arts = [r["type"] for r in rows if r["e"] == "ssa" and r["type"] in SA_TYPES]
        want_clicks, want_arts = oracle_run(rows, defs, soul_speed, clock)
        total["taps"] += len(phys) if kind != "sa" else 0
        total["false_sa"] += max(0, len(arts) - len(want_arts)) if kind != "sa" else 0
        if kind in ("spam", "heavy", "comboC", "comboB"):
            total["chains"] += 1
            total["chains_as_ideal"] += moves(clicks) == moves(want_clicks)
        total["rollbacks"] += rollbacks(rows)
        total["replays"] += replays(rows)
        total["pose_jumps"] += pose_jumps(rows)
        shown, missing = shown_not_done(rows, stalls.get(cond, 0))
        total["shown"] += shown
        total["shown_not_done"] += missing
        total["ghost_use"] += sum(1 for r in rows if r["e"] == "cecho" and r["what"] == "start")
        total["phys"] += len(phys)
        total["slot_packets"] += sum(1 for r in rows if r["e"] == "cslot")
        # Press -> local combo change, only for presses the client answered before the next press.
        for p, q in zip(phys, phys[1:] + [None]):
            limit = min(p["sched"] + 120, q["sched"] if q else 1e18)
            hit = next((r["t"] for r in rows if r["e"] == "ccombo" and r["src"] == "local" and p["sched"] <= r["t"] < limit), None)
            if hit:
                lag.append(hit - p["sched"])
        if kind in ("spam", "heavy"):
            c = spam[float(value)] if kind == "spam" else heavy[value]
            c["phys"] += len(phys)
            c["server_clicks"] += len(clicks)
            phantom = sum(1 for r in rows if r["e"] == "cuse" and r["why"] == "repeat")
            c["phantom"] += phantom
            c["swallowed"] += len(phys) + phantom - len(clicks)
            c["progress"] += sum(1 for _, s in clicks if s)
            c["progress_ideal"] += sum(1 for _, s in want_clicks if s)
            c["sa"] += len(arts)
            c["sa_ideal"] += len(want_arts)
            c["seconds"] += 15
        elif kind == "comboC":
            got = next((s for _, s in clicks[2:] if s), None) if len(clicks) > 2 else None
            reached = "combo_c" if any(s == "combo_c" for _, s in clicks) else (got or "nothing")
            combo_c[int(value)][reached if not arts else "SA"] += 1
            combo_c[int(value)]["ideal:" + str(want_clicks[2][1])] += 1
        elif kind == "attack":
            got = moves(server_clicks(rows, "L"))
            want = moves(oracle_run(rows, defs, soul_speed, clock, "L")[0])
            attack[int(value)]["ok" if got == want else "differs"] += 1
            attack[int(value)]["hits"] += sum(1 for r in rows if r["e"] == "shit")
        elif kind in ("robust", "air"):
            c = robust[value]
            c["n"] += 1
            c["presses"] += len(phys)
            c["executed"] += len(clicks)
            c["client_moves"] += len(played(rows, "ccombo"))
            c["server_moves"] += len(played(rows, "scombo"))
            c["sa"] += len(arts)
            c["same_end" if same_end(rows) else "different_end"] += 1
        elif kind == "dir":
            dirs[int(value)][next((s for _, s in clicks if s), "nothing")] += 1
        elif kind == "sa":
            sa[int(value)][arts[0] if arts else "none"] += 1
            sa[int(value)]["ideal:" + (want_arts[0] if want_arts else "none")] += 1
        elif kind == "comboB":
            order = [s for _, s in clicks if s and s.startswith("combo_b")]
            combo_b["n"] += 1
            combo_b["B7"] += "combo_b7" in order
            combo_b["B1"] += "combo_b1" in order
            combo_b["steps"] += len(order)
            combo_b["steps_ideal"] += sum(1 for _, s in want_clicks if s and s.startswith("combo_b"))
            combo_b["B7_ideal"] += any(s == "combo_b7" for _, s in want_clicks)
            combo_b["sa"] += len(arts)
    gaps = [b - a for a, b in zip(ticks, ticks[1:])]
    result["tps"] = round(1000 / st.mean(gaps), 1) if gaps else None
    result["feedback_ms"] = {"median": round(st.median(lag), 1), "p90": round(sorted(lag)[int(len(lag) * 0.9)], 1)} if lag else None
    result.update(spam={k: dict(v) for k, v in sorted(spam.items())}, heavy={k: dict(v) for k, v in sorted(heavy.items())}, comboC={k: dict(v) for k, v in sorted(combo_c.items())},
                  dir={k: dict(v) for k, v in sorted(dirs.items())}, sa={k: dict(v) for k, v in sorted(sa.items())},
                  comboB=dict(combo_b), robust={k: dict(v) for k, v in sorted(robust.items())}, attack={k: dict(v) for k, v in sorted(attack.items())}, total=dict(total))
    if session:
        best = max(session, key=lambda r: r.get("inputs", 0))
        result["session"] = {k: v for k, v in best.items() if k not in ("e", "t")}
    return result


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("results", nargs="+", help="directories written by run_matrix.py")
    ap.add_argument("--json", help="also write the full result here")
    ap.add_argument("--clock", choices=("sched", "t"), default="sched",
                    help="reference times: when the finger moved (sched) or when the game heard about it (t)")
    a = ap.parse_args()
    out = {}
    for d in map(pathlib.Path, a.results):
        names = [c["name"] for c in json.loads((d / "plan.json").read_text())["conditions"]]
        for name in names:
            out[d.name if len(names) == 1 else f"{d.name}/{name}"] = analyse(d, a.clock, name)
    if a.json:
        pathlib.Path(a.json).write_text(json.dumps(out, indent=1, ensure_ascii=False), encoding="utf-8")
    for name, r in out.items():
        print(f"\n== {name}: {r['trials']} trials, {r['tps']} TPS, press->client combo {r['feedback_ms']}, {r['total']}")
        for cps, c in r["spam"].items():
            print(f"  spam {cps:>4} cps: {c}")
        for name_, c in r["heavy"].items():
            print(f"  heavy {name_:>6}: {c}")
        for label in ("comboC", "attack", "dir", "sa", "robust"):
            for k, v in r[label].items():
                print(f"  {label} {k:>8}: {v}")
        if r["comboB"]:
            print("  comboB", r["comboB"])
        if "session" in r:
            print("  session", r["session"])


if __name__ == "__main__":
    main()
