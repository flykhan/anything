#!/usr/bin/env python3
"""Test the actual PTY relay on Linux with synthetic commands, not an Android runtime."""
import os
from pathlib import Path
import re
import select
import struct
import subprocess
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]
if os.getuid() == 0 or os.getuid() != os.geteuid():
    raise SystemExit("Use an ordinary non-root host account for the synthetic PTY test.")


def require(cond, message):
    if not cond:
        raise AssertionError(message)


def frame(opcode, payload=b""):
    return struct.pack(">BH", opcode, len(payload)) + payload


class Lab:
    def __init__(self, executable, temp):
        self.process = subprocess.Popen([str(executable)], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                        stderr=subprocess.PIPE, cwd=temp, env={
                                            "PATH": "/usr/bin:/bin", "HOME": temp,
                                            "TMPDIR": temp, "LANG": "C.UTF-8",
                                        })
        self.output = bytearray()

    def send(self, command):
        self.process.stdin.write(frame(1, command + b"\n"))
        self.process.stdin.flush()

    def until(self, pattern, seconds=4):
        deadline = time.monotonic() + seconds
        while time.monotonic() < deadline:
            seen = re.search(pattern, self.output)
            if seen:
                return seen
            if not select.select([self.process.stdout], [], [], max(0, deadline-time.monotonic()))[0]:
                break
            buf = os.read(self.process.stdout.fileno(), 8192)
            if not buf:
                break
            self.output += buf
            require(len(self.output) <= 512_000, "unexpected unbounded trace")
        raise AssertionError(f"Missing {pattern!r} in {bytes(self.output[-256:])!r}")

    def close(self):
        self.process.stdin.close()
        return self.process.wait(timeout=4)

    def reap(self):
        if self.process.poll() is None:
            self.process.kill()
            self.process.wait(timeout=4)
        self.process.stdout.close()
        self.process.stderr.close()
        if not self.process.stdin.closed:
            self.process.stdin.close()


with tempfile.TemporaryDirectory(prefix="anything-terminal-pty-test-") as temp:
    relay = Path(temp) / "pty-lab"
    subprocess.run(["cc", "-DPTY_HOST_TEST", "-std=c11", "-O2", "-fPIE", "-pie",
                    "-Wall", "-Wextra", "-Werror", "-Wl,-z,relro,-z,now",
                    str(ROOT / "app/src/debug/cpp/terminal_pty.c"), "-o", str(relay)], check=True)
    lab = Lab(relay, temp)
    try:
        count = lab.process.stdin.write(frame(1, b"test -t 0 && test -t 1 && test -t 2 && printf 'REAL-TTY:%s:%s\\n' \"$$\" \"$TERM\"\n")[:1])
        require(count == 1, "part one of fragmented protocol")
        lab.process.stdin.flush()
        lab.process.stdin.write(frame(1, b"test -t 0 && test -t 1 && test -t 2 && printf 'REAL-TTY:%s:%s\\n' \"$$\" \"$TERM\"\n")[1:])
        lab.process.stdin.flush()
        match = lab.until(rb"REAL-TTY:([0-9]+):dumb\r?\n")
        shell_pid = int(match.group(1))
        require(shell_pid != lab.process.pid and os.getsid(shell_pid) == shell_pid,
                "shell must have its own controlling terminal session")
        require(b"test -t" not in lab.output, "shell input echoed to the transcript")
        lab.process.stdin.write(frame(2, struct.pack(">HH", 27, 93)))
        lab.send(b"/usr/bin/stty size")
        lab.until(rb"27 93\r?\n")
        command = b"printf 'EXACT-MAXIMUM\\n' #"
        lab.send(command + b"x" * (4094 - len(command)))
        lab.until(rb"EXACT-MAXIMUM\r?\n")
        lab.send(b"printf 'SLEEP-STARTED\\n'; /bin/sleep 12")
        lab.until(rb"SLEEP-STARTED\r?\n")
        time.sleep(0.18)
        lab.process.stdin.write(frame(3))
        lab.send(b"printf 'INTERRUPTED-OK\\n'")
        lab.until(rb"INTERRUPTED-OK\r?\n", 3)
        lab.send(b"n=0; while [ $n -lt 3000 ]; do printf '012345678901234567890123456789\\n'; n=$((n+1)); done; printf 'BURST-OK\\n'")
        time.sleep(0.08)
        lab.until(rb"BURST-OK\r?\n")
        require(len(lab.output)>80_000, "relay did not fully drain large stdout")
        require(lab.close() == 0, "relay closes on its pipe EOF")
        try:
            os.kill(shell_pid, 0)  # Read-only existence check, only for the synthetic shell PID.
        except ProcessLookupError:
            pass
        else:
            raise AssertionError("private shell was not reaped")
        print("PASS real controlling tty, clean echo, exact canonical line, resize, Ctrl+C, bounded relay under output pressure and shell reap")
    finally:
        lab.reap()

    blocked = Lab(relay, temp)
    try:
        blocked.send(b"printf 'PRESSURE-BEGIN\\n'; n=0; while [ $n -lt 60000 ]; do printf '012345678901234567890123456789\\n'; n=$((n+1)); done")
        blocked.until(rb"PRESSURE-BEGIN\r?\n")
        time.sleep(0.1)  # let the parent stdout pipe fill; no more reads
        require(blocked.close() == 0, "stop blocked waiting for an unconsumed transcript")
        print("PASS managed shell closes while parent stopped draining output")
    finally:
        blocked.reap()

    for bad in (frame(99), b"\x01\x10\x00", frame(2, struct.pack(">HH", 0, 90)),
                frame(1, b"printf NEVER\x00\n"), frame(1, b"printf 'never'\nexit\n"),
                frame(1, b"printf 'not sent'\x7f\n")):
        lab = Lab(relay, temp)
        try:
            lab.process.stdin.write(bad)
            lab.process.stdin.flush()
            require(lab.process.wait(timeout=4) != 0, "malformed frame was not refused")
            require(b"NEVER" not in lab.process.stdout.read(), "malformed frame reached the shell")
        finally:
            lab.reap()
    print("PASS protocol rejects bad opcodes, payload lengths, terminal size and embedded controls")
