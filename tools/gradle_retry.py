"""Retry Gradle only for explicit HTTP 429 dependency-resolution failures.

Keep the real exit code for compiler, lint, test and other failures. No mirror,
version changes, skipped checks, or background retry. Logs stream unchanged.
"""
import re
import subprocess
import sys
import time

DELAYS = (15, 45)
RATE_LIMIT = re.compile(r"(?:Received status code 429 from server|HTTP(?: status)?(?: code)?[ :]+429)\b", re.I)
RESOLUTION = re.compile(r"Could not (?:resolve|get resource|GET|HEAD|download)", re.I)
CODE_FAILURE = re.compile(r"(?:\berror: |Compilation failed|Lint found .*errors|There were failing tests|AssertionError)", re.I)


def attempt(args):
    rate_limited = resolution = code_failure = False
    with subprocess.Popen(
        ["gradle", "--console=plain", *args],
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
        text=True, encoding="utf-8", errors="replace", bufsize=1,
    ) as proc:
        for line in proc.stdout:
            print(line, end="", flush=True)
            rate_limited |= bool(RATE_LIMIT.search(line))
            resolution |= bool(RESOLUTION.search(line))
            code_failure |= bool(CODE_FAILURE.search(line))
        code = proc.wait()
    return code, rate_limited and resolution and not code_failure


def run(args, invoke=attempt, sleep=time.sleep, delays=DELAYS):
    if not args:
        raise ValueError("Gradle task arguments required")
    for number in range(len(delays) + 1):
        code, retryable = invoke(args)
        if code == 0 or not retryable or number == len(delays):
            return code
        delay = delays[number]
        # stderr keeps redirected dependency inventory clean.
        print(f"Gradle dependency HTTP 429; retry {number + 1}/{len(delays)} in {delay}s.",
              file=sys.stderr, flush=True)
        sleep(delay)
    raise AssertionError("Unreachable")


if __name__ == "__main__":
    sys.exit(run(sys.argv[1:]))
