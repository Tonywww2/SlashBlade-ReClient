"""Writes the plan for looking at single frames: when the blade starts to move, and when its slashes appear. With --moves
the moves that carry the player along: how far they go.

on.json runs first, with ReClient. off.json follows in a second world, without it. Run it with
`run_matrix.py on.json <out> --solo --player-jvm=-Dtestbed.frames=true` and read it with tools/frames.py or tools/moves.py.
"""
import argparse
import json
import pathlib
import random

from make_pack_plan import conditions
from make_plan import press, spam, tap


def build(rng, reps):
    trials = []

    def add(kind, events, tail=1100, dummy=0, count=reps):
        for k in range(count):
            trials.append({"id": f"{kind}/0/{k}", "tailMs": tail, "dummy": dummy,
                           "events": sorted(events() if callable(events) else events, key=lambda e: e[0])})

    def chain(key, *gaps):
        t, events = 0.0, tap(0, key, press(rng))
        for gap in gaps:
            t += gap + rng.gauss(0, 10)
            events += tap(t, key, press(rng))
        return events

    def directed(direction):
        return [[0, "SHIFT", 1], [2, direction, 1], [260, direction, 0], [265, "SHIFT", 0]] + tap(60, "R", press(rng))

    add("tap", lambda: tap(0, "R", press(rng)), count=2 * reps)
    add("chain", lambda: chain("R", 230, 330, 500))
    add("comboC", lambda: chain("R", 230, 700))
    add("rapid", lambda: directed("W"))
    add("upper", lambda: directed("S"))
    add("art", lambda: tap(0, "R", 520), tail=1500)
    add("air", lambda: tap(0, "SPACE", 80) + [[t + 180, k, d] for t, k, d in chain("R", 250, 300)], tail=1500)
    add("left", lambda: chain("L", 230, 600), dummy=2.5)
    add("dodge", lambda: [[0, "S", 1], [300, "S", 0]] + tap(60, "V", 70))
    add("spam", lambda: spam(rng, 6.5, 4), count=1)
    return trials


def build_moves(reps):
    trials = []

    def add(kind, *parts, tail=1400, dummy=0):
        for k in range(reps):
            trials.append({"id": f"{kind}/0/{k}", "tailMs": tail, "dummy": dummy,
                           "events": sorted((e for part in parts for e in part), key=lambda e: e[0])})

    hold = lambda key, start, end: [[start, key, 1], [end, key, 0]]
    toward = lambda key, start, end: hold("SHIFT", start, end + 5) + hold(key, start + 2, end)
    jump = tap(0, "SPACE", 80)
    add("rapid", toward("W", 0, 260), tap(60, "R", 65))
    add("rapidhold", toward("W", 0, 900), tap(60, "R", 700), tail=2000)
    add("rising", toward("W", 0, 900), tap(60, "R", 700), tail=2000, dummy=3.0)
    add("upper", toward("S", 0, 260), tap(60, "R", 65), tail=2000)
    add("upperhold", toward("S", 0, 900), tap(60, "R", 600), tail=2200)
    add("cleave", jump, tap(180, "R", 65), toward("S", 380, 540), tap(430, "R", 65))
    add("rave", jump, tap(150, "R", 65), tap(380, "R", 65), tap(610, "R", 65), tail=1800)
    add("charge", tap(0, "R", 820), tail=2200)
    add("chain", tap(0, "R", 65), tap(230, "R", 65), tap(560, "R", 65), tap(1100, "R", 65), tail=1800)
    # Shorter than a client tick: SlashBlade alone does not see such a press.
    add("dodge", hold("S", 0, 300), tap(60, "V", 70), tail=700)
    add("dodgetap", hold("S", 0, 300), tap(60, "V", 15), tail=700)
    # The click comes while only the server knows about the dodge.
    for gap in (10, 40, 90, 140):
        add(f"dodge+{gap}", hold("S", 0, 300), tap(60, "V", 70), tap(60 + gap, "R", 65), tail=1200)
    add("trickup", hold("SHIFT", 0, 300), hold("W", 0, 300), tap(60, "V", 70))
    return trials


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out", help="directory for on.json and off.json")
    ap.add_argument("--conditions", default="lan,ping244")
    ap.add_argument("--reps", type=int, default=3)
    ap.add_argument("--blade", default="slashblade:yamato 2")
    ap.add_argument("--only-on", action="store_true", help="no comparison without ReClient")
    ap.add_argument("--moves", action="store_true", help="dashes, jumps and dodges instead of the slashes")
    ap.add_argument("--only", help="only trials whose name starts with this")
    a = ap.parse_args()
    trials = build_moves(a.reps) if a.moves else build(random.Random(20261223), a.reps)
    trials = [t for t in trials if t["id"].startswith(a.only or "")]
    common = {"blade": a.blade, "settleMs": 2000, "stopServer": True, "conditions": conditions(a.conditions), "trials": trials}
    out = pathlib.Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    (out / "on.json").write_text(json.dumps(common if a.only_on else dict(common, then="off.json")), encoding="utf-8")
    (out / "off.json").write_text(json.dumps(dict(common, reclient=False)), encoding="utf-8")
    ms = sum(t["events"][-1][0] + t["tailMs"] + 100 + 2 * c["restMs"] for c in common["conditions"] for t in trials)
    print(f"{len(trials)} trials x {len(common['conditions'])} conditions, about {ms / 60000:.1f} min per side")


if __name__ == "__main__":
    main()
