"""Prints what happened in one trial, both sides in one list: python3 timeline.py <result dir> <trial id>"""
import pathlib
import sys

from analyze import load_both, short, split_trials

HIDE = {"cpose", "cuse", "crel", "snext", "srel", "suse", "scmd", "spos"}


def main():
    directory, wanted = pathlib.Path(sys.argv[1]), sys.argv[2]
    show_all = len(sys.argv) > 3
    for cond, tid, rows in split_trials(*load_both(directory)):
        if tid != wanted:
            continue
        zero = next((r["t"] for r in rows if r["e"] == "phys"), rows[0]["t"])
        for r in rows:
            if r["e"] in HIDE and not show_all:
                continue
            rest = {k: short(v) if isinstance(v, str) else v for k, v in r.items() if k not in ("e", "t", "gt")}
            side = "client" if r["e"][0] in "cp" else "      server"
            print(f"{r['t'] - zero:9.1f}  {side:14} {r['e']:8} {rest}")


if __name__ == "__main__":
    main()
