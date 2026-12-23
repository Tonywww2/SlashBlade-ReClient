"""Writes the plan for a test inside a whole modpack: single player, network delay simulated in the game itself.

on.json runs first, with ReClient. off.json follows in a second world, without it, as the comparison.
"""
import argparse
import json
import pathlib
import random

from make_plan import CONDITIONS, build_trials, spam, tap

# One or two of every kind: a pack takes minutes to start, so the test itself is kept short.
CHOSEN = {"spam/6.5/0", "spam/10/0", "comboC/600/0", "comboC/800/0", "dir/0/0", "sa/330/0", "sa/520/0", "comboB/0/0",
          "attack/600/0", "air/rave/0"}
INTERFERENCE = {"robust/swap/0", "robust/stopuse/0", "robust/cooldown/0", "robust/dim/0"}


def conditions(names):
    result = []
    for name in names.split(","):
        up, down, tps, rest, *stall = CONDITIONS[name]
        result.append({"name": name, "net": f"{up} {down}", "tps": tps, "restMs": rest, "stall": stall[0] if stall else "0"})
    return result


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out", help="directory for on.json and off.json")
    ap.add_argument("--on", default="ping120_j20,tps_spike")
    ap.add_argument("--off", default="ping120_j20,tps_spike")
    ap.add_argument("--extra", default="ping120_j20", help="condition for the interference trials and the tour through all blades")
    ap.add_argument("--per-mod", type=int, default=1, help="named blades of every mod in the tour")
    ap.add_argument("--blade", default="slashblade:yamato 2")
    ap.add_argument("--setup", action="append", default=[], help="control line before the first trial, e.g. 'soul 20000' or 'cmd <command>'")
    a = ap.parse_args()
    rng = random.Random(20261222)
    quick = build_trials(rng, ["spam", "comboC", "dir", "sa", "comboB", "attack", "air"], 1, True)
    quick = [t for t in quick if t["id"] in CHOSEN]
    extra = [t for t in build_trials(rng, ["robust"], 1, True) if t["id"] in INTERFERENCE]
    # Directional moves until the points run out: the client shows them at once, the server refuses the later ones.
    rapid = lambda t: [[t, "SHIFT", 1], [t + 2, "W", 1], [t + 230, "W", 0], [t + 235, "SHIFT", 0]] + tap(t + 40, "R", 65)
    extra.append({"id": "points/low/0", "tailMs": 900, "before": "points 900",
                  "events": sorted(rapid(0) + rapid(900) + rapid(1800) + tap(2700, "R", 65) + tap(2930, "R", 65), key=lambda e: e[0])})
    extra.append({"id": "points/art/0", "tailMs": 900, "before": "points 900",
                  "events": tap(0, "R", 500) + tap(1500, "R", 500) + tap(3000, "R", 65) + tap(3230, "R", 65)})
    for t in quick + extra:
        t.setdefault("dummy", 0)
    for t in extra:
        t["only"] = a.extra
    # Every blade: the ground chain with a pause, a directional move and a full charge.
    tour = tap(0, "R", 65) + tap(230, "R", 65) + tap(560, "R", 65) + tap(1100, "R", 65) + rapid(1900) + tap(3000, "R", 520)
    common = {"blade": a.blade, "settleMs": 2000, "setup": a.setup, "stopServer": True}
    out = pathlib.Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    warm_up = {"id": "warmup/0/0", "tailMs": 500, "dummy": 0, "events": spam(rng, 6.5, 8)}
    on = dict(common, conditions=conditions(a.on), trials=[dict(warm_up, only=a.on.split(",")[0])] + quick + extra, then="off.json",
              tour={"condition": a.extra, "perMod": a.per_mod,
                    "trial": {"tailMs": 900, "dummy": 0, "events": sorted(tour, key=lambda e: e[0])}})
    off = dict(common, reclient=False, conditions=conditions(a.off), trials=[dict(warm_up, only=a.off.split(",")[0])] + quick)
    for name, plan in (("on", on), ("off", off)):
        (out / f"{name}.json").write_text(json.dumps(plan), encoding="utf-8")
        ms = sum(t["events"][-1][0] + t["tailMs"] + 100 + 2 * c["restMs"] for c in plan["conditions"] for t in plan["trials"]
                 if t.get("only", c["name"]) == c["name"])
        print(f"{name}: about {ms / 60000:.1f} min" + (" and 6 s per blade" if name == "on" else ""))


if __name__ == "__main__":
    main()
