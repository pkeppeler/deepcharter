---
status: accepted
---

# The pre-push hook leaves out a tool test only when a change of prose cannot reach it

[#2454](https://github.com/pkeppeler/deepcharter/issues/2454): the hook ran every Python tool test one after another, on a docs-only push too. Running them in parallel is not enough to bring such a push under 90 seconds in a 4-core container, so some have to be left out.

## Decision

- **Only a change of prose.** A test is left out only when every path the push changes is under `docs/` or ends in `.md`. For any other change the rule cannot tell, and every test runs: the generators read sources, resources, language files and data by paths built in too many ways.
- **Judged from the test's own code, on each push.** `tools/tool_test_reads.py` reads the test, what it imports and the tool scripts and data files it names. The test runs when that holds a path naming the changed one, a listing or glob that could return it, a command that is not on a short list of known ones (ffmpeg, ffprobe, this Python on a literal tool, `git init/add/commit/config`), a computed `.py` path, an import from outside Python and `tools/`, or code the rule does not look into (`eval`, `runpy`, a computed import). There is no list of test names, and nothing to keep up to date.
- **No record of earlier runs.** Tracing the files each test opens on a run, and skipping it while they are unchanged, was considered. A trace misses what a child program reads and what a test only asks about (`exists`), the macOS the user pushes from has no tracer that needs no rights, and every new container starts with no record.
- **CI is unchanged.** It runs every test, on a batch at the latest.

## Consequences

- The rule reads text, so it can be wrong: a path put together from pieces or read from a file outside `tools/`, what `python -c` code does beyond the paths it spells, an `exists` probe, and a way of reading files that the rule's lists do not know are not seen. CI runs every test, so the cost of such a miss is a red merge batch, not a hidden fault.
- A new test is judged like the others. One that reads prose in a way the rule cannot see has to say the path in a string.
- A change to a tool, a source file or a workflow runs every test, in parallel only.
