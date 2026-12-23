"""How far moves carry the player: forward distance and highest point of every trial, and which move it ended with. With and
without ReClient.

usage: moves.py <result dir> [move]     with a move: every client tick of it, with the count SlashBlade goes by

A move pushes the player in the first few ticks of its state. If the client counts them differently, the right move comes
out, with the right slashes, and still goes only half as far.
"""
import pathlib
import sys
from collections import Counter

from frames import load, short


def main():
    out = pathlib.Path(sys.argv[1])
    wanted = sys.argv[2] if len(sys.argv) > 2 else None
    table = {}
    for name, label in (("2-client.jsonl", "vanilla"), ("client.jsonl", "ReClient")):
        if not (out / name).exists():
            continue
        for trial in load(out / name):
            kind = trial["id"].split("/")[0]
            ticks = [e for e in trial["events"] if e["e"] == "cact"]
            if not ticks or wanted and kind != wanted:
                continue
            if wanted:
                print(label, trial["cond"], trial["id"])
                for e in ticks:
                    print("  %d  %-24s count %2d  z %6.2f  y %6.2f  speed %5.2f" % (e["n"], short(e["combo"]), e["el"], e["z"], e["y"], e["vz"]))
                continue
            played = [short(e["combo"]) for e in ticks if not short(e["combo"]).startswith(("none", "standby")) and "_end" not in e["combo"]]
            row = table.setdefault((kind, trial["cond"], label), ([], Counter()))
            row[0].append("%.1f/%.1f" % (ticks[-1]["z"] - ticks[0]["z"], max(e["y"] for e in ticks) - ticks[0]["y"]))
            row[1][played[-1] if played else "none"] += 1
    for (kind, cond, label), (ways, last) in sorted(table.items()):
        print("%-10s %-9s %-8s %s   %s" % (kind, cond, label, "  ".join(ways), ", ".join(f"{k} x{n}" for k, n in last.most_common())))


if __name__ == "__main__":
    main()
