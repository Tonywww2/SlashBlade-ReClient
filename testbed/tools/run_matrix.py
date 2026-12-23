"""Runs one plan: proxy, LAN host (integrated server) and the player under test, then collects both logs.

Everything is started from plain command lines written by `gradlew writeLaunchFiles`; no window is clicked.
"""
import argparse
import os
import pathlib
import shutil
import socket
import subprocess
import sys
import time

ROOT = pathlib.Path(__file__).resolve().parent.parent
LAUNCH = ROOT / "build" / "launch"

OPTIONS = """version:3465
enableVsync:false
fullscreen:false
renderDistance:2
simulationDistance:5
maxFps:{fps}
pauseOnLostFocus:false
tutorialStep:none
narrator:0
skipMultiplayerWarning:true
joinedFirstServer:true
onboardAccessibility:false
soundCategory_master:0.0
toggleCrouch:false
toggleSprint:false
"""


def wait_port(port, proc, seconds):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if proc.poll() is not None:
            raise SystemExit(f"process exited with {proc.returncode} before port {port} opened")
        with socket.socket() as s:
            s.settimeout(0.5)
            if s.connect_ex(("127.0.0.1", port)) == 0:
                return
        time.sleep(0.5)
    raise SystemExit(f"port {port} did not open within {seconds} s")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("plan")
    ap.add_argument("out", help="result directory")
    ap.add_argument("--render", action="store_true", help="render the world (needs a GPU)")
    ap.add_argument("--fps", type=int, default=120)
    ap.add_argument("--timeout", type=int, default=4 * 3600)
    ap.add_argument("--solo", action="store_true", help="single player: one process is both client and server, delay simulated inside")
    ap.add_argument("--real-input", metavar="DISPLAY", help="press real keys with tools/real_input.py on an X display that "
                    "only the player uses, e.g. :98 (Linux, Xvfb)")
    ap.add_argument("--reclient-config", help="slashblade_reclient-common.toml to use on both sides")
    ap.add_argument("--player-jvm", default="", help="more JVM options for the player, separated by spaces")
    ap.add_argument("--player-launch", help="launch directory of another testbed build for the player, e.g. to mix mod versions")
    a = ap.parse_args()

    out = pathlib.Path(a.out).resolve()
    out.mkdir(parents=True, exist_ok=True)
    java = (LAUNCH / "java.path").read_text().strip()
    env = {k: v for k, v in os.environ.items() if k not in ("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS")}

    dirs = {}
    launch = {"host": LAUNCH, "player": pathlib.Path(a.player_launch).resolve() if a.player_launch else LAUNCH, "solo": LAUNCH}
    for role, fps in (("host", 20), ("player", a.fps), ("solo", a.fps)):
        d = ROOT / "run" / role
        if role != "player" and (d / "saves").exists():
            shutil.rmtree(d / "saves")
        (d / "config").mkdir(parents=True, exist_ok=True)
        (d / "options.txt").write_text(OPTIONS.format(fps=fps))
        if not a.render:
            (d / "config" / "fml.toml").write_text("earlyWindowControl = false\n")
        config = d / "config" / "slashblade_reclient-common.toml"
        if a.reclient_config:
            shutil.copy(a.reclient_config, config)
        else:
            config.unlink(missing_ok=True)
        dirs[role] = d

    def game(role, props, args):
        cmd = [java, f"-Dtestbed.role={role}", f"-Dtestbed.skipRender={'false' if a.render and role != 'host' else 'true'}"]
        cmd += props + [f"@{launch[role] / 'runClient.args'}", "--width", "854", "--height", "480"] + args
        log = open(out / f"{role}.console.log", "w", encoding="utf-8", errors="replace")
        role_env = dict(env)
        for line in (launch[role] / "runClient.env").read_text(encoding="utf-8").splitlines():
            key, _, value = line.partition("=")
            role_env[key] = value
        return subprocess.Popen(cmd, cwd=dirs[role], env=role_env, stdout=log, stderr=subprocess.STDOUT)

    procs = []
    try:
        shutil.copy(a.plan, out / "plan.json")
        plan_arg = f"-Dtestbed.plan={pathlib.Path(a.plan).resolve()}"
        if a.solo:
            solo = game("solo", [f"-Dtestbed.serverLog={out / 'server.jsonl'}", f"-Dtestbed.clientLog={out / 'client.jsonl'}", plan_arg]
                        + a.player_jvm.split(), ["--username", "Tester"])
            procs.append(solo)
            print("player exited", solo.wait(timeout=a.timeout), flush=True)
            return
        proxy = subprocess.Popen([java, str(ROOT / "tools" / "NetemProxy.java"), "25566", "25565", "25599"], env=env,
                                 stdout=open(out / "proxy.log", "w"), stderr=subprocess.STDOUT)
        procs.append(proxy)
        host = game("host", [f"-Dtestbed.serverLog={out / 'server.jsonl'}"], ["--username", "Host"])
        procs.append(host)
        wait_port(25565, host, 420)
        print("host ready", flush=True)
        props = [f"-Dtestbed.clientLog={out / 'client.jsonl'}", plan_arg] + a.player_jvm.split()
        if a.real_input:
            env["DISPLAY"] = a.real_input
            props.append("-Dtestbed.realInputPort=25597")
            procs.append(subprocess.Popen([sys.executable, str(ROOT / "tools" / "real_input.py"), "--display", a.real_input,
                                           "--log", str(out / "real_input.jsonl")]))
        player = game("player", props,
                      ["--username", "Tester", "--quickPlayMultiplayer", "127.0.0.1:25566"])
        procs.append(player)
        code = player.wait(timeout=a.timeout)
        print("player exited", code, flush=True)
        host.wait(timeout=60)
    finally:
        # Only processes this script started.
        for p in reversed(procs):
            if p.poll() is None:
                p.terminate()
                try:
                    p.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    p.kill()


if __name__ == "__main__":
    sys.exit(main())
