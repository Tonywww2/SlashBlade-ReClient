"""Do two runs of the same plan produce the same slashes? python3 compare.py <result dir A> <result dir B>

Compares what SlashBlade itself fired, for every trial in which both runs played the same moves: which combo state, on
which tick of it, at which angle. Meant for an unmodified run against one with ReClient at 0 ms and 20 TPS.
"""
import pathlib
import sys
from collections import Counter

from analyze import load_both, moves, server_clicks, short, split_trials


def trials(directory):
    directory = pathlib.Path(directory)
    out = {}
    for _, tid, rows in split_trials(*load_both(directory)):
        slashes = [(short(r["combo"]), r["el"], round(r["roll"], 1)) for r in rows if r["e"] == "sslash"]
        states = [short(r["combo"]) for r in rows if r["e"] == "scombo"]
        arts = [(r["type"], short(r["to"])) for r in rows if r["e"] == "ssa"]
        hits = sum(1 for r in rows if r["e"] == "shit")
        out[tid] = (moves(server_clicks(rows)) + moves(server_clicks(rows, "L")), states, slashes, arts, hits)
    return out


def main():
    a, b = trials(sys.argv[1]), trials(sys.argv[2])
    total = Counter()
    for tid in a:
        if tid not in b:
            continue
        total["trials"] += 1
        if a[tid][0] != b[tid][0] or a[tid][3] != b[tid][3]:
            total["other moves"] += 1
            continue
        total["same moves"] += 1
        same = True
        for name, x, y in zip(("states", "slashes"), a[tid][1:3], b[tid][1:3]):
            if x != y:
                same = False
                print(f"{tid}: {name} differ\n  A {x}\n  B {y}")
        total["identical" if same else "different"] += 1
        total["slashes"] += len(a[tid][2])
        total["hits A"] += a[tid][4]
        total["hits B"] += b[tid][4]
    print(dict(total))


if __name__ == "__main__":
    main()
