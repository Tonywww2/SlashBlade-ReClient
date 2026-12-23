"""Writes a plan.json: network/TPS conditions x scripted input trials. Same seed, same physical input everywhere."""
import argparse
import json
import random

CONDITIONS = {
    # name: (up, down, tps, restMs[, client stall])    delays are one way, in ms; stall = "<every ms> <ms>"
    "lan":          ("0", "0", "20", 400),
    "ping60":       ("30~3", "30~3", "20", 450),
    "ping120_j20":  ("60~20", "60~20", "20", 600),
    "ping200_j60":  ("100~60", "100~60", "20", 900),
    "ping244":      ("122~2", "122~2", "20", 900),
    "tps10":        ("0", "0", "fixed 100", 900),
    "tps5":         ("0", "0", "fixed 200", 1500),
    "tps_spike":    ("0", "0", "spike 1500 450", 900),
    "ping120_tps10": ("60~20", "60~20", "fixed 100", 1100),
    "hitch":        ("0", "0", "20", 500, "1500 200"),
    "loss":         ("40~5!0.04,250", "40~5!0.04,250", "20", 900),
    "outage":       ("40~5!0.01,1200", "40~5!0.01,1200", "20", 1800),
}


def tap(t, key, down):
    return [[round(t, 1), key, 1], [round(t + down, 1), key, 0]]


def spam(rng, cps, seconds):
    """Human-like clicking: period varies about 10%, the button is down for about half of it, 80 ms at most."""
    events, t = [], 0.0
    base = 1000.0 / cps
    while t < seconds * 1000:
        period = max(60.0, rng.gauss(base, base * 0.10))
        down = min(max(35.0, rng.gauss(min(80.0, base * 0.5), 9.0)), period - 25.0)
        events += tap(t, "R", down)
        t += period
    return events


def heavy_spam(rng, cps, duty, seconds):
    """Same clicking rate, but the button stays down for a fixed share of the period (heavy finger)."""
    events, t = [], 0.0
    base = 1000.0 / cps
    while t < seconds * 1000:
        period = max(60.0, rng.gauss(base, base * 0.10))
        down = min(max(35.0, rng.gauss(base * duty, 9.0)), period - 25.0, 125.0)
        events += tap(t, "R", down)
        t += period
    return events


def press(rng):
    return max(35.0, rng.gauss(65.0, 10.0))


def build_trials(rng, parts, reps, quick=False):
    trials = []
    few = lambda values, *picked: picked if quick else values

    def add(kind, tail, events, **extra):
        trials.append({"id": kind, "tailMs": tail, "events": sorted(events, key=lambda e: e[0]), **extra})

    if "spam" in parts:
        for cps in few((5, 6.5, 8, 10), 6.5, 10):
            for k in range(1 if quick else 2):
                add(f"spam/{cps}/{k}", 900, spam(rng, cps, 10 if quick else 15))
    if "comboC" in parts:
        for gap in few((400, 500, 600, 700, 800, 900, 1000, 1100, 1200), 400, 600, 800, 1000):
            for k in range(reps):
                g1 = rng.gauss(230, 10)
                g2 = gap + rng.gauss(0, 8)
                add(f"comboC/{gap}/{k}", 350, tap(0, "R", press(rng)) + tap(g1, "R", press(rng)) + tap(g1 + g2, "R", press(rng)))
    if "dir" in parts:
        for lead in few((0, 15, 30, 60, 120), 0, 30):
            for k in range(reps):
                ev = [[0, "SHIFT", 1], [round(rng.uniform(0, 5), 1), "W", 1]]
                ev += tap(lead + 6, "R", press(rng))
                ev += [[lead + 220, "W", 0], [lead + 230, "SHIFT", 0]]
                add(f"dir/{lead}/{k}", 300, ev)
    if "sa" in parts:
        for hold in few((200, 250, 300, 350, 400, 450, 500, 550, 600, 650, 700, 800, 900), 200, 330, 520, 770):
            for k in range(reps):
                add(f"sa/{hold}/{k}", 300, tap(0, "R", hold + rng.gauss(0, 6)))
    if "comboB" in parts:
        for k in range(2 if quick else max(6, reps)):
            ev, t = [], 0.0
            for gap in (0, 230, 230, 880, 520, 270, 270, 270, 270, 270):
                t += gap + (rng.gauss(0, 12) if gap else 0)
                ev += tap(t, "R", press(rng))
            add(f"comboB/0/{k}", 400, ev)
    if "attack" in parts:
        # Left clicks on a dummy: the same chain as right clicks, without charging.
        for gap in few((400, 600, 900, 1100), 600):
            for k in range(reps):
                g1 = rng.gauss(230, 10)
                g2 = gap + rng.gauss(0, 8)
                add(f"attack/{gap}/{k}", 350, tap(0, "L", press(rng)) + tap(g1, "L", press(rng)) + tap(g1 + g2, "L", press(rng)), dummy=2.5)
    if "air" in parts:
        # Aerial moves: landing ends or changes them, and both sides notice that in ticks of their own.
        def chain(t, *gaps):
            events = tap(t, "R", press(rng))
            for gap in gaps:
                t += gap + rng.gauss(0, 10)
                events += tap(t, "R", press(rng))
            return events

        for k in range(reps):
            back = lambda t: [[t, "SHIFT", 1], [t + 5, "S", 1], [t + 160, "S", 0], [t + 165, "SHIFT", 0]]
            add(f"air/rave/{k}", 900, tap(0, "SPACE", 80) + chain(150, 230, 230, 400, 230, 230))
            add(f"air/cleave/{k}", 900, tap(0, "SPACE", 80) + chain(180) + back(380) + chain(430) + chain(rng.uniform(850, 1150), 230, 230))
            add(f"air/upper/{k}", 900, back(0) + chain(40) + chain(rng.uniform(450, 650), 230, 230, 400))
    if "heavy" in parts:
        for cps, duty in ((6.5, 0.55), (6.5, 0.65), (8, 0.65), (8, 0.75)):
            for k in range(2):
                add(f"heavy/{cps}@{int(duty * 100)}/{k}", 900, heavy_spam(rng, cps, duty, 15))
    if "robust" in parts:
        # The same clicking while something interferes; "@" events are done by the server on its own.
        for k in range(max(2, reps // 2)):
            at = lambda low, high: round(rng.uniform(low, high), 1)
            add(f"robust/set/{k}", 900, spam(rng, 6.5, 3) + [[at(500, 1100), "@set slashblade:none", 1], [at(1500, 2400), "@set slashblade:none", 1]])
            add(f"robust/setcombo/{k}", 900, spam(rng, 5, 3) + [[at(500, 2400), "@set slashblade:combo_c", 1]])
            add(f"robust/deny/{k}", 900, spam(rng, 6.5, 4) + [[at(900, 1100), "@deny on", 1], [at(2100, 2300), "@deny off", 1]])
            add(f"robust/copy/{k}", 900, spam(rng, 6.5, 3) + [[at(500, 1100), "@copy", 1], [at(1500, 2400), "@copy", 1]])
            add(f"robust/stopuse/{k}", 600, tap(0, "R", 900) + [[at(250, 400), "@stopuse", 1]] + tap(1400, "R", 60) + tap(1640, "R", 60))
            add(f"robust/swap/{k}", 900, spam(rng, 6.5, 4) + tap(at(700, 900), "2", 40) + tap(at(1500, 1700), "1", 40)
                + tap(at(2200, 2400), "3", 40) + tap(at(2800, 3000), "1", 40))
            add(f"robust/shield/{k}", 600, tap(0, "4", 40) + tap(150, "R", 400) + tap(700, "1", 40) + tap(800, "R", 60) + tap(1040, "R", 60))
            add(f"robust/screen/{k}", 900, tap(0, "R", 1000) + tap(at(300, 500), "T", 40) + tap(800, "ESC", 40) + tap(1400, "R", 60) + tap(1640, "R", 60))
            add(f"robust/kill/{k}", 900, spam(rng, 6.5, 5) + [[at(900, 1500), "@kill", 1]])
            add(f"robust/dim/{k}", 900, spam(rng, 6.5, 6) + [[at(900, 1500), "@dim minecraft:the_nether", 1]])
            add(f"robust/cooldown/{k}", 900, spam(rng, 6.5, 4) + [[at(900, 1500), "@cooldown 20", 1]])
    if any("dummy" in t for t in trials):
        for t in trials:
            t.setdefault("dummy", 0)
    return trials


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out")
    ap.add_argument("--conditions", default=",".join(CONDITIONS))
    ap.add_argument("--parts", default="spam,comboC,dir,sa,comboB")
    ap.add_argument("--reps", type=int, default=6)
    ap.add_argument("--quick", action="store_true", help="a short version of every part, about 1.5 minutes per condition")
    ap.add_argument("--blade", default="slashblade:yamato 2", help="named blade id and soul speed level")
    ap.add_argument("--seed", type=int, default=20261222)
    a = ap.parse_args()
    rng = random.Random(a.seed)
    trials = build_trials(rng, a.parts.split(","), a.reps, a.quick)
    conditions = []
    for name in a.conditions.split(","):
        up, down, tps, rest, *stall = CONDITIONS[name]
        conditions.append({"name": name, "net": f"{up} {down}", "tps": tps, "restMs": rest, "stall": stall[0] if stall else "0"})
    plan = {"blade": a.blade, "settleMs": 3000, "stopServer": True, "conditions": conditions, "trials": trials}
    with open(a.out, "w", encoding="utf-8") as f:
        json.dump(plan, f)
    secs = sum(sum(t["events"][-1][0] + t["tailMs"] + 100 + 2 * c["restMs"] for t in trials) / 1000 + 3 for c in conditions)
    print(f"{len(trials)} trials x {len(conditions)} conditions, about {secs / 60:.0f} min")


if __name__ == "__main__":
    main()
