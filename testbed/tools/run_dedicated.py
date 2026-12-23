"""Starts a dedicated (GameTest) server with ReClient and runs the server side tests in src/reclient. No client, no EULA
prompt, no open port. Needs `gradlew writeLaunchFiles -PreclientJar=<jar>`.
"""
import os
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
LAUNCH = ROOT / "build" / "launch"


def main():
    run = ROOT / "run" / "dedicated"
    run.mkdir(parents=True, exist_ok=True)
    env = {k: v for k, v in os.environ.items() if k not in ("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS")}
    for line in (LAUNCH / "runServer.env").read_text(encoding="utf-8").splitlines():
        key, _, value = line.partition("=")
        env[key] = value
    cmd = [(LAUNCH / "java.path").read_text().strip(), "-Dforge.gameTestServer=true", "-Dforge.enableGameTest=true",
           "-Dforge.enabledGameTestNamespaces=reclient_testbed", f"@{LAUNCH / 'runServer.args'}", "nogui"]
    log = run / "console.log"
    with open(log, "w", encoding="utf-8", errors="replace") as out:
        code = subprocess.run(cmd, cwd=run, env=env, stdout=out, stderr=subprocess.STDOUT, timeout=600).returncode
    text = log.read_text(encoding="utf-8", errors="replace")
    for line in text.splitlines():
        if re.search(r"tests? (passed|failed|completed)|required test|failed!|NoClassDef|ClassNotFound|slashbladereclient.*(Exception|Error)", line):
            print(line)
    print("exit code", code, "- full log:", log)
    return code


if __name__ == "__main__":
    sys.exit(main())
