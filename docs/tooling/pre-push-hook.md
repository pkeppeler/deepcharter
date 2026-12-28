# Pre-push hook

`.githooks/pre-push` gives early feedback before CI. It first fails on a committed merge-conflict marker in any tracked file (`tools/tests/conflict_markers.py`, #490; under a second). It then runs the comment-length gate on each pushed tip (`tools/comment_length_gate.py --fetch --head <sha>`, #1222; it fetches `origin/main` first, and `--head` makes it read the pushed commit, not the working tree, #2043). Next, on each pushed tip, the reworded-lang gate (`tools/lang_repeat_gate.py --head <sha>`, #2374; under 1 s), and then the repo lints (see below). It then runs the fast part of CI's build in one Gradle run (see Gradle step below), then the Python tool tests (see Tool tests below), with shellcheck beside them. It also runs the gate fixture checks with `tools/tests/gate_checks.py`, which feeds every fixture tree to the `generateGametestModJson` scan in one Gradle run (`checkGametestFixtures`). They take about 7 s together when warm. `gate_checks.py room_carver` runs one check. A cold Gradle daemon makes the first push after a restart slower. CI is still the gate. The hook does not run GameTests, and of the bash tool tests only the repo lints. The hook runs Python through `tools/py` (uv on the version in `.python-version`); a missing `uv` stops the hook before any check, with the install hint. A push whose range changes nothing Gradle reads (no path under `src/`, `gradle/` or `config/`, no `*.gradle.kts`, lockfile, `gradle.properties`, `gradlew`, `tools/*.java` or gate-check fixture under `tools/tests/`) skips the Gradle checks and gate-check steps and says so. The skip decision reads the pushed range (renames are not followed, so a source moved out of `src/` still counts), but the checks run on the working tree, which can differ from the pushed commits; this is accepted. A new branch is compared with `origin/main`; an unreadable range runs everything. CI always runs everything. The repo lints, tool unit tests and shellcheck still run on such a push.

## Tool tests

`tools/tool_tests.py` runs `tools/tests/test_*.py` in parallel: one part for each core, split by the weights CI uses (`tools/ci_tool_parts.py`, `tools/tests/ci-tool-test-weights.txt`), each part one unittest process as in CI. A test file with no weight counts 2 s and runs, and the hook says how many there are. The tests share the working tree, so a test writes only in a directory of its own.

A part's output is printed only when it fails, as one block, followed by a `FAIL tools/tests/<file>: <test>` line for each failed test. A worker that is killed or exits early, a part still running after 900 s (`DEEPCHARTER_TOOL_TEST_SECONDS`; it is stopped with everything it started), a file with no test in it and a run with no file at all each fail and say which. Ctrl-C, TERM, HUP and Ctrl-\ end every worker.

**Workers.** As many as the cores the process may use (`DEEPCHARTER_TOOL_TEST_JOBS`): 4 in a cloud container, 8 on the user's Mac. A worker is one core of Python or ffmpeg and a few hundred MB, so 8 fit the Mac's 16 GB. The limit is for the machine, not the run: each part holds one of that many file locks (`/tmp/deepcharter-tool-test-slots-<uid>/`), so two hooks at once share the cores, and the second one waits for a free slot and says so. It gives up after 30 minutes with none (`DEEPCHARTER_TOOL_TEST_SLOT_WAIT`). A Gradle build beside them is not counted: it has its own lock, and the two then share the cores. Neither is the shellcheck that runs beside them. Some tests start programs side by side themselves (`tools/tests/libm_nudge.py`), so the load can pass the core count for a while.

**Left out.** When every pushed path is prose (under `docs/`, or `*.md`), a test that cannot reach any of them is not run, and the hook names it. `tools/tool_test_reads.py` decides from each test's own code; its header says what makes a test run and what it cannot see ([ADR 0257](../adr/0257-the-pre-push-hook-leaves-out-a-tool-test-only-when-a-change-of-prose-cannot-reach-it.md)). `tools/py tools/tool_test_reads.py <path>...` prints the verdict for every file with its reason. Any other change, and a range whose base cannot be read, runs them all. CI runs all of them.

**Times.** The whole hook on a cloud container (4 cores, 16 GB, Linux), three runs each on 2026-12-25, before and after #2454:

| Push | Before (s) | After (s) |
|---|---|---|
| Docs only | 509, 524, 533 | 70, 67, 73 |
| One Java file | 1046, 742, 692 | 438, 342, 301 |
| One tool | 479, 504, 511 | 192, 177, 182 |

The first Java run of each set followed a change of sources in the measuring worktree, so Gradle had more to redo (5 minutes of it in the first "before" run, on a new worktree). Not measured on the Mac. The parts are balanced by the weights of a CI runner, so here one of the four runs about 70 s longer than the others on a full run.

## Repo lints

CI skips drafts, so a source file that breaks a repo-wide shell lint was first seen when it stopped a merge batch (#2447). `tools/repo-lints.sh` runs the shell tests that judge the repo's own files, in parallel, on every push the hook checks, a docs-only one too. A failure prints `FAIL repo lint <test file>:` and that test's output, which names the file at fault.

A test says in its header comment whether the hook runs it: the header of `tools/repo-lints.sh` gives the `# repo-lint` forms, and `tools/repo-lints.sh --list` prints each marked test.

`tools/tests/test_repo_lints.py` fails a shell test that reads the repo's own files and has no marker. Its docstring says how it judges that and what it cannot see.

Like the unit tests and shellcheck, the lints read the working tree, not the pushed commits: an uncommitted fix passes a push that does not hold it, and an uncommitted break refuses one. CI reads the commits.

Each is named as it is waited on, one still running after 120 s is stopped and fails, and Ctrl-C stops them all. Time: about 10 s together on a 4-core Linux box. The longest one sets it.

## Gradle step

One run: `./gradlew compileJava compileClientJava compileGametestJava compileHitchProbe spotlessCheck generateGametestModJson` plus the source-scanning gate tasks (`checkColourGate`, `checkConstantParams`, `checkEntityQueryGate`, `checkEnumSwitchGate`, `checkFixedPosGate`, `checkInputLiteralGate`, `checkKeepClearGate`, `checkLang`, `checkNullMarkedGate`, `checkOrphanCommentGate`, `checkRecordHolderGate`). Checkstyle, `buildHealth`, the jars and the remaining gates are left to CI's `check`. Up-to-date tasks are skipped, so a warm run redoes only what the branch changed. The hook prints a notice before waiting for the lock, then the build budget once it holds the lock, so the wait is not counted. Gradle's output is shown, and on failure the hook names the failing task (`pre-push: Gradle task :spotlessJavaCheck failed`).

Time: the printed budget is 120 s warm and 600 s cold (87 s measured warm, on a loaded 4-core box).

`tools/shellcheck.sh` holds the pinned shellcheck version and the file list. CI installs that version. The hook warns if your local shellcheck differs from the pin, and skips shellcheck with a warning if it is not installed.

It skips pushes that only delete a branch and pushes to `pr-media`. On failure it prints which step failed.

`core.hooksPath` can be one absolute path that every worktree shares. The hook therefore finds the tree being pushed with `git rev-parse --show-toplevel`. If that tree has its own `.githooks/pre-push`, the hook runs that copy, so each branch is checked by its own hook version against its own sources. Otherwise it checks that tree with the hook it has.

The Gradle step waits if another Gradle build holds the lock, and the hook says so. Press Ctrl-C and push with `--no-verify` to skip, only in the cases below. If the pushing process already holds that lock (a push inside `flock`), the hook fails at once and says so, because waiting would last until the timeout. The lock is `flock` on `$(git rev-parse --git-common-dir)/gradle-slot.lock`, one file for every worktree of the clone, or on `DEEPCHARTER_GRADLE_LOCK` when set. The Gradle checks and the gate checks both take it. The wait ends after `DEEPCHARTER_GRADLE_LOCK_WAIT` seconds (default 1800) with a message naming the lock. Without `flock` (macOS has none) the hook runs Gradle unlocked.

The SessionStart hook (`.claude/hooks/session-start.sh`) sets `core.hooksPath` to `.githooks` when it is unset, and leaves any set value alone. To enable it by hand:

```
git config core.hooksPath .githooks
```

The setting lives in the clone's shared `.git/config`, so every worktree of the clone gets the hook.

## JDK 25 for the gate checks

The test-only, enum-switch and constant-parameter fixture checks run `java` and `javac` from `PATH` and need JDK 25 or newer. The hook's own Gradle step needs no help, since its daemon JVM comes from `gradle/gradle-daemon-jvm.properties`. When the Gradle step runs (a push whose range changes a Gradle input; otherwise the gate checks are skipped too), the hook then finds a JDK 25 with `tools/lib/jdk25.sh` (#1632): `java` on `PATH` when it is 25 or newer, else the lowest qualifying JDK Gradle provisioned under `${GRADLE_USER_HOME:-~/.gradle}/jdks` (Linux and macOS layouts). It puts that JDK first on `PATH` and in `JAVA_HOME` for the `gate_checks.py` step: its javac and java calls, and the Gradle client it starts for the fixture batch. A cloud container (system java 21) therefore pushes with no manual step: the Gradle step itself provisions the daemon's JDK 25 there on a fresh machine. It never downloads a JDK. With none found the push fails, naming what `java` on `PATH` is, each JDK it rejected and every place it looked.

## `--no-verify`

A push never skips the hook, with these exceptions:

- `tools/merge-batch.sh` pushes its `batch/<stamp>` integration branch and the landing commit to `main` with `--no-verify`. The hook checks the working tree, and the batch's CI runs the same checks on the same tree, so the batch push gains nothing from running it.
- The hook itself is broken on `main` (say so in the PR).
- A machine cannot run Gradle at all (a docs-only branch there already skips it).

A hook that fails on your own change is a fix to make, not a bypass. A push that needs `--no-verify` says why in the PR's Decisions.
