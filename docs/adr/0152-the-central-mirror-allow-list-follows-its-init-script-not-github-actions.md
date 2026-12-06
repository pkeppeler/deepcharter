---
status: accepted
---

# The Central mirror's allow-list follows its init script, not GITHUB_ACTIONS

Issue #1632. Amends [ADR 0101](0101-ci-resolves-maven-central-from-googles-mirror-of-it.md). The cloud environment's setup script warms Gradle's cache through `tools/ci-gradle-resolve.sh` with `GITHUB_ACTIONS=true`, because Maven Central throttles shared cloud egress as it throttles GitHub's runners. That installs `gradle/ci-central-mirror.init.gradle.kts` into the container's `~/.gradle/init.d`. Every later Gradle call there routes Central to Google's mirror, and with `GITHUB_ACTIONS` unset the project allow-list refused the mirror: the pre-push hook's Gradle step failed in about a second with "Project repositories outside Loom's own and GeckoLib's: [MavenRepo]". Sessions got past it only because the environment also sets `GITHUB_ACTIONS=true` for every command, which tells every tool that reads it that it runs on GitHub Actions.

## Decision

- **The project repository allow-list accepts the mirror, and refuses Central, wherever the init script applies**: on GitHub Actions (unchanged), or on any machine whose Gradle start parameters list `ci-central-mirror.init.gradle.kts` among their init scripts (`gradle.startParameter.allInitScripts`, which covers `init.d` and `--init-script`). Everywhere else it accepts Central and refuses the mirror, as before. The allow-list moves from `build.gradle.kts` into `gradle/repository-allow-list.gradle.kts`, which `build.gradle.kts` applies, so that `tools/tests/mirror_allow_list_gate_check.py` can apply it to a scratch project and run all three cases (Actions without the script refuses Central; the script off Actions accepts the mirror; neither refuses the mirror) offline in about 20 s, under `gate_checks.py`.
- **CI keeps its loud failure.** On GitHub Actions the mirror is still required, so a job that missed the init script still fails on the allow-list instead of going back to Central in silence. The init script's own checks of the settings repositories are unchanged.
- **What this gives up.** ADR 0101 also failed a copy of the init script that reached a dev machine's `init.d` by accident. Such a copy now resolves Central from the mirror without complaint. That is accepted: every artifact is pinned by `gradle/verification-metadata.xml` and the lockfiles whichever host serves it, so the copy changes where files come from, never what they are, and removing it is the fix.

## Consequences

- A cloud container no longer needs `GITHUB_ACTIONS=true` in its environment for local Gradle builds. Whether to drop that variable from the `deepcharter` environment is the user's call: the setup script's warm-up sets it on its own command line, and dropping it stops tools such as `tools/record-evidence.sh` from printing GitHub's `::warning::` lines in a session.
- To revert ADR 0101, the condition goes with the swap: `allowedRepositoryUrls` in `gradle/repository-allow-list.gradle.kts` gets Central's URL unconditionally, and the gate check goes.
