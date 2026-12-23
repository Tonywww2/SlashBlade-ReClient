"""Presses real keys and buttons on an X display at given times. Linux only, needs python-xlib.

The game process sends "<ms> <key> <1|0>" lines (ms on the monotonic clock, which is System.nanoTime in Java) to the
port; an empty line answers "ok" after everything sent so far was pressed. Used with run_matrix.py --real-input: the
events take the whole way through the window system and GLFW, so slow frames delay them like they would on a real PC.
"""
import argparse
import json
import socket
import time

from Xlib import X, XK, display
from Xlib.ext import xtest

BUTTONS = {"L": 1, "M": 2, "R": 3}
KEYS = {"SHIFT": "Shift_L", "SPACE": "space", "ESC": "Escape"}


def game_window(root):
    """The largest mapped window: the game is the only program on this display."""
    best, size = None, 0
    for w in root.query_tree().children:
        g = w.get_geometry()
        if w.get_attributes().map_state == X.IsViewable and g.width * g.height > size:
            best, size = w, g.width * g.height
    return best


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--display", required=True)
    ap.add_argument("--port", type=int, default=25597)
    ap.add_argument("--log", required=True)
    a = ap.parse_args()
    d = display.Display(a.display)
    root = d.screen().root
    log = open(a.log, "w", encoding="utf-8")
    server = socket.create_server(("127.0.0.1", a.port))
    conn, _ = server.accept()
    lines = conn.makefile("r")
    w = game_window(root)
    g = w.get_geometry()
    w.set_input_focus(X.RevertToParent, X.CurrentTime)
    xtest.fake_input(d, X.MotionNotify, x=g.x + g.width // 2, y=g.y + g.height // 2)
    d.sync()
    conn.sendall(b"ready\n")
    for line in lines:
        if not line.strip():
            conn.sendall(b"ok\n")
            continue
        at, key, down = line.split()
        at, down = float(at), down == "1"
        while (left := at - time.monotonic_ns() / 1e6) > 0:
            time.sleep(left / 1000 if left > 2 else 0)
        if key in BUTTONS:
            xtest.fake_input(d, X.ButtonPress if down else X.ButtonRelease, BUTTONS[key])
        else:
            code = d.keysym_to_keycode(XK.string_to_keysym(KEYS.get(key, key.lower())))
            xtest.fake_input(d, X.KeyPress if down else X.KeyRelease, code)
        d.sync()
        now = time.monotonic_ns() / 1e6
        log.write(json.dumps({"e": "phys", "t": round(now, 3), "key": key, "down": down, "sched": round(now, 3), "n": 0}) + "\n")
        log.flush()


if __name__ == "__main__":
    main()
