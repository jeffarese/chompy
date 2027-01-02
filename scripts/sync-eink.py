"""Run from a clean eink checkout. Merge the author's main locally, never push."""
from pathlib import Path
import re
import subprocess
import sys

GRADLE = Path("app/build.gradle.kts")
UPSTREAM = "https://github.com/jeffarese/chompy.git"
VERSION = re.compile(r'(?m)^( +)versionCode = (\d+)\n\1versionName = "([0-9.]+)"$')


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def version(text):
    matches = VERSION.findall(text)
    if len(matches) != 1:
        sys.exit("Review the changed Android version format before merging.")
    _, code, name = matches[0]
    parts = tuple(map(int, name.split(".")))
    if len(parts) not in (3, 4):
        sys.exit("Expected a three- or four-part version.")
    return int(code), parts


def bump(local, upstream):
    code, current = local
    up_code, incoming = upstream
    base = max(current[:3], incoming[:3])
    patch = current[3] + 1 if len(current) == 4 and current[:3] == base else 1
    return max(code, up_code) + 1, ".".join(map(str, (*base, patch)))


def sync():
    if git("branch", "--show-current") != "eink" or git("status", "--porcelain"):
        sys.exit("Use a clean eink checkout.")
    subprocess.run(["git", "fetch", "--no-tags", UPSTREAM, "main"], check=True)
    tip = git("rev-parse", "FETCH_HEAD")
    if git("merge-base", "HEAD", tip) == tip:
        print("Already up to date.")
        return
    code, name = bump(version(GRADLE.read_text()), version(git("show", f"{tip}:{GRADLE}")))
    merge = subprocess.run(["git", "merge", "--no-ff", "--no-commit", tip])
    if merge.returncode:
        # Only version numbers are mechanical. Never discard an upstream change
        # to settings, Kotlin, Android configuration, or any other source file.
        if git("diff", "--name-only", "--diff-filter=U") != str(GRADLE):
            sys.exit("Review merge conflicts locally. Nothing was pushed.")
        base = git("show", f":1:{GRADLE}")
        incoming = git("show", f":3:{GRADLE}")
        if VERSION.sub("", base) != VERSION.sub("", incoming):
            sys.exit("Review upstream build changes manually. Nothing was pushed.")
        text = git("show", f":2:{GRADLE}") + "\n"
    else:
        text = GRADLE.read_text()
    version(text)
    updated = VERSION.sub(lambda m: f'{m[1]}versionCode = {code}\n{m[1]}versionName = "{name}"', text)
    GRADLE.write_text(updated)
    subprocess.run(["git", "add", str(GRADLE)], check=True)
    subprocess.run(["git", "diff", "--cached", "--check"], check=True)
    subprocess.run(["git", "commit", "-m", f"Merge Chompy {tip[:10]} into E-Ink {name}"], check=True)


if __name__ == "__main__":
    sync()
