#!/usr/bin/env python3
"""Merge upstream into the feature branch, renumbering upstream's migrations.

The fork ships its own migration 79 and phones already ran it, so every upstream
migration N >= 79 must be N + 1 here, along with the Kotlin code that names it.
Anything else that conflicts is left for a person: the merge is aborted and the
script exits with an error.

Usage: merge_upstream.py <upstream-ref>
"""
import re
import subprocess
import sys
from pathlib import Path

FORK = 79
MIGRATIONS = "core/data/src/commonMain/sqldelight/migrations"
CODE = "core/data/src"


def git(*args, check=True):
    return subprocess.run(["git", *args], check=check, text=True, stdout=subprocess.PIPE).stdout


def show(ref, path):
    result = subprocess.run(["git", "show", f"{ref}:{path}"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    return result.stdout if result.returncode == 0 else None


def migrations(ref):
    names = (Path(p).name for p in git("ls-tree", "--name-only", ref, MIGRATIONS + "/").split())
    return {int(n[:-4]): show(ref, f"{MIGRATIONS}/{n}") for n in names if re.fullmatch(r"\d+\.sqm", n)}


def shift_code(text):
    if text is None:
        return None
    after = lambda m: m[1] + str(int(m[2]) + (int(m[2]) >= FORK))
    text = re.sub(r"(\b[aA]fterVersion\(?)(\d+)", after, text.decode())
    text = re.sub(r"(\bmigrations/)(\d+)(?=\.sqm)", after, text)
    # A schema at version 79 has not run migration 79 yet, so only later versions move.
    version = lambda n: str(int(n) + (int(n) > FORK))
    text = re.sub(
        r"(Schema\.migrate\(\s*\w+,\s*)(\d+)(,\s*)(\d+)?",
        lambda m: m[1] + version(m[2]) + m[3] + (version(m[4]) if m[4] else ""),
        text,
    )
    return text.encode()


def stop(message):
    subprocess.run(["git", "merge", "--abort"], stderr=subprocess.DEVNULL)
    print(f"::error::{message}")
    sys.exit(1)


def main(upstream):
    base = git("merge-base", "HEAD", upstream).strip()
    if base == git("rev-parse", upstream).strip():
        print("Upstream is already merged.")
        return

    ours, old, new = migrations("HEAD"), migrations(base), migrations(upstream)
    expected = {(n + 1 if n >= FORK else n): sql for n, sql in old.items()}
    expected[FORK] = ours.get(FORK)
    if b"websiteHost" not in (ours.get(FORK) or b"") or ours != expected:
        stop(f"The branch's migrations are not upstream's plus the fork's {FORK}.sqm. Merge upstream by hand.")
    edited = sorted(n for n in old if new.get(n) != old[n])
    if edited:
        stop(f"Upstream changed or removed existing migrations {edited}, which phones may already have run. Merge upstream by hand.")

    # Only needs rewriting when upstream's numbers differ from ours, and only safe
    # when the branch's copy has no edits beyond the renumbering.
    rewrites = {}
    for path in git("ls-tree", "-r", "--name-only", upstream, CODE).splitlines():
        if not path.endswith(".kt"):
            continue
        raw = show(upstream, path)
        shifted = shift_code(raw)
        if shifted == raw:
            continue
        if show("HEAD", path) != shift_code(show(base, path)):
            stop(f"{path} names a migration number and also has fork changes. Merge upstream by hand.")
        rewrites[path] = shifted

    subprocess.run(["git", "merge", "--no-commit", "--no-ff", upstream])
    if not Path(git("rev-parse", "--git-path", "MERGE_HEAD").strip()).exists():
        stop("The merge could not start.")

    for n, sql in new.items():
        if n >= FORK:
            rewrites[f"{MIGRATIONS}/{n + 1}.sqm"] = sql
    rewrites[f"{MIGRATIONS}/{FORK}.sqm"] = ours[FORK]
    for path, content in rewrites.items():
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        Path(path).write_bytes(content)
    git("add", "--", *rewrites)

    conflicts = git("diff", "--name-only", "--diff-filter=U").split()
    if conflicts:
        stop("Upstream conflicts with the feature branch in " + ", ".join(conflicts) + ". Merge upstream by hand, then run this workflow again.")

    git("commit", "--no-edit")
    added = sorted(set(new) - set(old))
    print("Merged upstream." + (f" New upstream migrations {added} became {[n + 1 for n in added]}." if added else ""))


if __name__ == "__main__":
    main(sys.argv[1])
