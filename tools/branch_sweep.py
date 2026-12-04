#!/usr/bin/env python3
"""Plan the one-time sweep of remote branches whose work is on main (#1852). Prints, never deletes.

tools/branch-sweep.sh runs this and does the deleting (tools/lib/branch-delete.sh), so the delete logic lives once.
Reads from the clone's origin (`git ls-remote`, `git log origin/main`, which the caller fetched) and GitHub REST
(`gh api`, every PR and the open issues). Prints one tab-separated line per remote branch:

    delete<TAB><branch><TAB><tip sha><TAB><reason>
    keep<TAB><branch><TAB><tip sha><TAB><reason>

A branch is deleted only when its work is on main and nothing still owns it:
- never `main`, `pr-media` or `renovate/*`, a branch with an open PR, or an `<issue>-<slug>` branch whose issue is open;
- a PR from it landed (its number is in a main subject as `(#N)`, a main subject says `Regenerate roadmap after batch
  #N`, or GitHub has it merged) and the tip is still that PR's head, which `refs/pull/<n>/head` keeps reachable;
- or its tip is an ancestor of origin/main and a PR from it landed or its `<issue>-` prefix names an issue that is not
  open (a fresh branch cut from main, such as a batch before its PR opens, has nothing yet and is kept);
- or it is a `batch/*` branch whose batch PR closed without landing (the batch tool retires those and meant to delete
  them, but the cloud proxy refused the REST delete) and its tip is still that PR's head.
Everything else is kept, with the reason.
"""

import json
import re
import subprocess
import sys

REPO = "pkeppeler/deepcharter"
PROTECTED = {"main", "pr-media"}
LANDED_SUBJECT = re.compile(r"\(#(\d+)\)\s*$")
LANDED_BATCH = re.compile(r"^Regenerate roadmap after batch #(\d+)\b")
ISSUE_BRANCH = re.compile(r"^(\d+)-")


def run(*args):
    return subprocess.run(args, check=True, capture_output=True, text=True).stdout


def gh_pages(path):
    """Every item of a paged REST list (explicit pages: `--paginate` can stop after the first)."""
    items, page = [], 1
    sep = "&" if "?" in path else "?"
    while True:
        batch = json.loads(run("gh", "api", f"{path}{sep}per_page=100&page={page}"))
        items.extend(batch)
        if len(batch) < 100:
            return items
        page += 1


def remote_branches():
    out = {}
    for line in run("git", "ls-remote", "--heads", "origin").splitlines():
        sha, ref = line.split("\t")
        out[ref.removeprefix("refs/heads/")] = sha
    return out


def landed_numbers():
    """PR numbers main says landed: `(#N)` subjects and the batch PRs a roadmap commit names."""
    landed = set()
    for subject in run("git", "log", "--format=%s", "origin/main").splitlines():
        for rx in (LANDED_SUBJECT, LANDED_BATCH):
            m = rx.search(subject)
            if m:
                landed.add(int(m.group(1)))
    return landed


def on_main(sha):
    if subprocess.run(["git", "cat-file", "-e", f"{sha}^{{commit}}"], capture_output=True).returncode != 0:
        return False  # not fetched, so not on the fetched origin/main
    return subprocess.run(["git", "merge-base", "--is-ancestor", sha, "origin/main"], capture_output=True).returncode == 0


def decide(branch, tip, prs, landed, open_issues, tip_on_main):
    """('delete' | 'keep', reason) for one branch. prs: the PRs whose head is this branch."""
    if branch in PROTECTED or branch.startswith("renovate/"):
        return "keep", "protected"
    open_prs = [p for p in prs if p["state"] == "open"]
    if open_prs:
        return "keep", f"open PR #{open_prs[0]['number']}"
    m = ISSUE_BRANCH.match(branch)
    if m and int(m.group(1)) in open_issues:
        return "keep", f"issue #{m.group(1)} is open"
    done = [p for p in prs if p["number"] in landed or p.get("merged_at")]
    for p in done:
        if p["head"]["sha"] == tip:
            return "delete", f"PR #{p['number']} landed; the tip is its head"
    if tip_on_main and (done or m):
        return "delete", "the tip is on main"
    if done:
        p = done[0]
        return "keep", f"PR #{p['number']} landed, but the tip {tip[:9]} is past its head {p['head']['sha'][:9]}"
    if tip_on_main:
        return "keep", "no PR, tip on main, may be new"
    if branch.startswith("batch/"):
        for p in prs:
            if p["head"]["sha"] == tip:
                return "delete", f"batch PR #{p['number']} closed without landing; the tip is its head"
        return "keep", "batch branch with no closed batch PR at its tip"
    if prs:
        return "keep", f"PR #{prs[0]['number']} closed without landing"
    return "keep", "no PR, and the tip is not on main"


def main():
    branches = remote_branches()
    landed = landed_numbers()
    by_head = {}
    for p in gh_pages(f"repos/{REPO}/pulls?state=all"):
        # A fork's PR can share a branch name with ours: only this repo's heads count (a deleted fork's repo is null).
        if ((p["head"].get("repo") or {}).get("full_name")) == REPO:
            by_head.setdefault(p["head"]["ref"], []).append(p)
    open_issues = {i["number"] for i in gh_pages(f"repos/{REPO}/issues?state=open") if "pull_request" not in i}
    for branch in sorted(branches):
        tip = branches[branch]
        verdict, reason = decide(branch, tip, by_head.get(branch, []), landed, open_issues, on_main(tip))
        print(f"{verdict}\t{branch}\t{tip}\t{reason}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
