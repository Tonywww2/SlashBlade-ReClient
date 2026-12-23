"""What single frames showed: how soon the blade moves after a key, how often its motion jumps, and when slashes appear.

usage: frames.py <result dir> [trial id] ...     client.jsonl is the run with ReClient, 2-client.jsonl the one without
"""
import json
import pathlib
import statistics
import sys
from collections import defaultdict


def load(path):
    trials, current, cond = [], None, None
    for line in open(path, encoding="utf-8"):
        try:
            e = json.loads(line)
        except ValueError:
            continue
        if e["e"] == "trial":
            current = {"cond": e["cond"], "id": e["id"], "events": []}
            trials.append(current)
        elif e["e"] == "trial_end":
            current = None
        elif current is not None:
            current["events"].append(e)
    return trials


def short(combo):
    return combo.split(":")[-1]


def study(trial):
    """Every press with what was drawn until the next one."""
    ev = trial["events"]
    frames = [e for e in ev if e["e"] == "cdraw"]
    spawns = [e for e in ev if e["e"] == "cspawn" and not e.get("hidden")]
    keys = [e for e in ev if e["e"] == "phys" and e["down"] and e["key"] in ("R", "L", "V")]
    result = []
    for i, key in enumerate(keys):
        end = keys[i + 1]["t"] if i + 1 < len(keys) else float("inf")
        before = [f for f in frames if f["t"] <= key["t"]]
        after = [f for f in frames if key["t"] < f["t"] < end]
        if not before or not after:
            continue
        last, began, jumps = before[-1], None, []
        for f in after:
            step = f["ms"] - last["ms"]
            real = f["t"] - last["t"]
            changed = f["combo"] != last["combo"]
            if began is None:
                if changed or step < -20:
                    began = f
            elif not changed and abs(step - real) > 25:
                jumps.append((f["t"] - key["t"], step - real))
            last = f
        mine = [s for s in spawns if key["t"] < s["t"] < end]
        slashes = []
        for s in mine:
            shown = [f for f in after if f["t"] <= s["t"]]
            slashes.append((s["t"] - key["t"], short(shown[-1]["combo"]) if shown else "-", shown[-1]["ms"] if shown else 0, short(s["type"])))
        result.append({"key": key["key"], "began": began and began["t"] - key["t"], "combo": began and short(began["combo"]),
                       "at": began and began["ms"], "jumps": jumps, "slashes": slashes})
    return result


def server_slashes(path):
    """How many slashes the server made in every trial, and in which moves."""
    result, current = {}, None
    for line in open(path, encoding="utf-8"):
        try:
            e = json.loads(line)
        except ValueError:
            continue
        if e["e"] == "mark" and e["text"].startswith("trial "):
            current = result.setdefault(tuple(e["text"].split(" ")[1:3]), [])
        elif e["e"] == "mark" and e["text"].startswith("trial_end"):
            current = None
        elif e["e"] == "sslash" and current is not None:
            current.append(short(e["combo"]))
    return result


def compare(trials, server):
    """Every slash of the server has to be seen exactly once."""
    same = wrong = here = 0
    sounds = defaultdict(int)
    for trial in trials:
        seen = [e for e in trial["events"] if e["e"] == "cspawn" and not e.get("hidden") and short(e["type"]) == "slash_effect"]
        made = server.get((trial["cond"], trial["id"]), [])
        here += sum(e["id"] < 0 for e in seen)
        for e in trial["events"]:
            if e["e"] == "csound":
                sounds[e["sound"]] += 1
        if len(seen) == len(made):
            same += len(made)
        else:
            wrong += 1
            print(f"  {trial['cond']} {trial['id']}: {len(made)} made by the server, {len(seen)} seen", made)
    print(f"slashes: {same} seen exactly once, {here} of them shown by the client itself; {wrong} trials differ")
    print("sounds:", dict(sorted(sounds.items(), key=lambda x: -x[1])))


def main():
    out = pathlib.Path(sys.argv[1])
    wanted = sys.argv[2:]
    for name, label in (("client.jsonl", "ReClient"), ("2-client.jsonl", "vanilla")):
        if not (out / name).exists():
            continue
        groups = defaultdict(list)
        for trial in load(out / name):
            if wanted and not any(trial["id"].startswith(w) for w in wanted):
                continue
            for press in study(trial):
                groups[(trial["cond"], trial["id"].split("/")[0])].append(press)
                if wanted:
                    print(label, trial["cond"], trial["id"], press["key"], press["combo"],
                          "began %s at %s" % (press["began"] and round(press["began"]), press["at"] and round(press["at"])),
                          "jumps", [(round(a), round(b)) for a, b in press["jumps"]],
                          "slashes", [(round(a), c, round(m)) for a, c, m, _ in press["slashes"]])
        if wanted:
            continue
        print(f"== {label}")
        server = out / name.replace("client", "server")
        if server.exists():
            compare(load(out / name), server_slashes(server))
        for (cond, kind), presses in groups.items():
            began = [p["began"] for p in presses if p["began"] is not None]
            jumps = [j for p in presses for j in p["jumps"]]
            first = [p["slashes"][0] for p in presses if p["slashes"]]
            line = f"{cond:9} {kind:7} presses {len(presses):3}  moved {len(began):3}"
            if began:
                line += f"  after {statistics.median(began):4.0f} (max {max(began):4.0f}) ms"
            line += f"  jumps {len(jumps):3}"
            if jumps:
                line += f" (median {statistics.median(b for _, b in jumps):5.0f} ms, at {statistics.median(a for a, _ in jumps):4.0f})"
            if first:
                line += f"  first slash after {statistics.median(s[0] for s in first):4.0f} ms, blade then at {statistics.median(s[2] for s in first):4.0f}"
            print(line)


if __name__ == "__main__":
    main()
