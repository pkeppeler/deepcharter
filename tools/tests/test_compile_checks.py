"""The compile jobs that shards wait for, `compile` (ci.yml) and `client-compile` (client-tests.yml), compile with -PskipErrorProne=true,
so Error Prone and NullAway must run on the same tree somewhere the merge gate requires (#2681, #2698, ADR 0128): in ci.yml's two
compile-checks jobs, which `build` needs, or in build-checks when the plan skips the compile job. This fails when that stops, or when the
flag reaches another compile.

Its limit: it reads the workflows and build.gradle.kts, and does not compile. What the flag does to a compile was checked by hand (the PR)."""
import re
import subprocess
import unittest
from pathlib import Path

import git_env
from build_jobs_gate_check import gradle_calls
from test_ci_affected import plan

REPO = Path(__file__).resolve().parents[2]
FLAG = "skipErrorProne"
CI = (REPO / ".github/workflows/ci.yml").read_text()
CLIENT = (REPO / ".github/workflows/client-tests.yml").read_text()
BUILD = (REPO / "build.gradle.kts").read_text()
SCRIPTS = {str(path.relative_to(REPO)): path.read_text() for path in [REPO / "settings.gradle.kts", *sorted((REPO / "gradle").glob("*.kts"))]}
# The files that may name the flag. Prose under docs/ may too: nothing runs it.
MAY_NAME = {"build.gradle.kts", ".github/workflows/ci.yml", ".github/workflows/client-tests.yml", "tools/tests/test_compile_checks.py", "tools/tests/test_client_shards.py"}
UNCHECKED_COMPILE = f"      - run: tools/ci-gradle-resolve.sh classes clientClasses gametestClasses -P{FLAG}=true\n"
# The one Gradle step of each compile-checks job, and the jobs it waits for. Gametest compiles against the compile job's main and client.
CHECKS = {
    "check-main": ("      - run: tools/ci-gradle-resolve.sh classes clientClasses\n", "[setup, plan]"),
    "check-gametest": ("      - run: tools/ci-gradle-resolve.sh gametestClasses ${{ steps.compiled.outputs.skip && '-x compileJava "
                       "-x compileClientJava' || '' }}\n", "[setup, plan, compile]"),
}
FLAG_BLOCK = """	if (skipErrorProne) {
		options.errorprone.enabled = false
"""


NEEDS = ("    needs: [plan, compile, check-main, check-gametest, build, checks, style, health, ci-stalls, build-again, checks-again, "
         "check-gametest-again, style-again, health-again, ci-stalls-again, build-third, checks-third, check-gametest-third, style-third, "
         "health-third]\n")


def job(workflow: str, key: str) -> str:
    match = re.search(rf"^  {re.escape(key)}:\n(.*?)(?=^  \S|\Z)", workflow, re.M | re.S)
    assert match, f"no {key} job"
    return match[1]


def plain_step(found: list[str], key: str, text: str, call: str) -> None:
    """Adds why this job does not run `call` as a step that always runs and fails the job."""
    steps = [step for step in re.split(r"^(?=      - )", text, flags=re.M) if call in step]
    if len(steps) != 1:
        found.append(f"the {key} job does not make its Gradle call once, as written")
    elif re.findall(r"^        ([\w-]+):", steps[0], re.M):
        found.append(f"the {key} job's Gradle step has a key beside `run`: it might not run, or might not fail")
    if "continue-on-error" in text:
        found.append(f"the {key} job has a continue-on-error")


def unchecked(ci: str) -> list[str]:
    """Why this ci.yml text does not check every source set with Error Prone in jobs that `build` needs."""
    found = []
    compile_job = job(ci, "compile")
    plain_step(found, "compile", compile_job, UNCHECKED_COMPILE)
    condition = re.search(r"^    if: (.*)$", compile_job, re.M)
    if not condition or "needs.plan.outputs.game-java == 'true'" not in condition[1]:
        found.append("the compile job does not run for every change to game Java")
    aggregate = job(ci, "build-result")
    needed = re.search(r"^    needs: \[(.*)\]$", aggregate, re.M)
    for key, (call, needs) in CHECKS.items():
        if not re.search(rf"^  {key}:$", ci, re.M):
            found.append(f"there is no {key} job")
            continue
        text = job(ci, key)
        plain_step(found, key, text, call)
        if re.search(r"^    needs: (.*)$", text, re.M)[1] != needs:
            found.append(f"the {key} job does not wait for {needs} alone")
        own = re.search(r"^    if: (.*)$", text, re.M)
        if not own or not condition or own[1] != condition[1]:
            found.append(f"the {key} job does not run exactly when the compile job does")
        if not needed or key not in needed[1].split(", "):
            found.append(f"the build aggregate does not need the {key} job")
    if ci.count(FLAG) != 1 or len(re.findall("errorprone", ci, re.I)) != 1:
        found.append("ci.yml names Error Prone or the flag beside the one call of the compile job")
    return found


# Every Gradle form that turns Error Prone, or all it finds, off: assigned, set, or called, on the extension or in its block.
OFF = re.compile(r"\b(?:isEnabled|enabled|disableAllChecks|allErrorsAsWarnings)\b\s*(?:=|\.\s*(?:set|value|convention)\b)"
                 r"|\bsetEnabled\b|\bCheckSeverity\s*\.\s*OFF\b|\bdisable\s*\(\s*\"NullAway\"")


def loosened(build: str, scripts: dict[str, str]) -> list[str]:
    """Where this build.gradle.kts text, or another Gradle script, leaves the checks out beside the one place the flag does."""
    found = [f"{name} names Error Prone: it is set up in build.gradle.kts alone" for name, text in scripts.items() if re.search("errorprone", text, re.I)]
    if build.count(FLAG_BLOCK) != 1:
        found.append("build.gradle.kts does not turn Error Prone off for the flag alone")
    return found + [f"build.gradle.kts turns a check off with '{off[0]}'" for off in OFF.finditer(build.replace(FLAG_BLOCK, "", 1))]


def compiles_left_out(words: list[str]) -> list[str]:
    """The compile tasks that a Gradle call excludes."""
    return [task for option, task in zip(words, words[1:]) if option in ("-x", "--exclude-task") and re.search("compile|classes", task, re.I)]


def verdict(**results: str) -> int:
    """The exit code of the `build` aggregate's first step for these job results, on a full run that changes game Java."""
    script = job(CI, "build-result").split("        run: |\n", 1)[1].split("\n      - ", 1)[0]
    env = {"PLAN": "success", "COMPILE": "success", "CHECK_MAIN": "success", "CHECK_GAMETEST": "success", "SHARDS": "success", "CHECKS": "success", "STYLE": "success", "HEALTH": "success",
           "COUNT": "3", "NEEDED": "true", "FULL": "false", "WARM": "true", "GAME_JAVA": "true", "PATH": "/usr/bin:/bin", **results}
    body = "\n".join(line[10:] for line in script.splitlines())
    return subprocess.run(["bash", "-c", body], env=env, capture_output=True, text=True, check=False).returncode


class CompileChecksTest(unittest.TestCase):
    def test_ci_checks_every_source_set_of_a_game_java_change(self):
        self.assertEqual([], unchecked(CI), "client-compile leaves Error Prone out because ci.yml runs it (ADR 0128): keep it there, or "
                         "drop -PskipErrorProne=true from client-tests.yml")

    def test_a_ci_that_stops_checking_fails(self):
        compile_job = job(CI, "compile")
        condition = re.search(r"^    if: .*game-java == 'true'.*$", compile_job, re.M)[0]
        plants = {
            "the property in the environment": ("\njobs:\n", f"\nenv:\n  ORG_GRADLE_PROJECT_{FLAG}: 1\njobs:\n"),
            "a trigger that game Java does not start": (compile_job, compile_job.replace("game-java == 'true'", "server-full == 'true'")),
            "a compile job that leaves a source set out": (UNCHECKED_COMPILE, UNCHECKED_COMPILE.replace(" gametestClasses", "")),
        }
        for key, (call, needs) in CHECKS.items():
            own = job(CI, key)
            plants |= {
                f"{key}: the flag": (call, call.replace("\n", f" -P{FLAG}=true\n")),
                f"{key}: a commented-out call": (call, call.replace("- run", "# - run")),
                f"{key}: a step that never runs": (call, call + "        if: false\n"),
                f"{key}: a step that may fail": (call, call + "        continue-on-error: true\n"),
                f"{key}: a job that may fail": (own, own.replace("    needs:", "    continue-on-error: true\n    needs:")),
                f"{key}: a narrower trigger": (own, own.replace(condition, condition.replace("game-java", "server-full"))),
                f"{key}: no job": (f"  {key}:\n", f"  {key}-gone:\n"),
                f"{key}: not needed by build": (NEEDS, NEEDS.replace(f" {key},", "")),
            }
        plants["check-gametest: gametest skipped"] = (CHECKS["check-gametest"][0],
                                                      CHECKS["check-gametest"][0].replace("compileClientJava", "compileClientJava -x compileGametestJava"))
        for name, (old, new) in plants.items():
            with self.subTest(name):
                self.assertEqual(1, CI.count(old), "the plant's text is not in ci.yml once")
                self.assertNotEqual([], unchecked(CI.replace(old, new)))

    def test_every_change_to_java_is_checked_whatever_the_tier(self):
        for source_set in ("main", "client", "gametest"):
            with self.subTest(source_set):
                planned = plan([f"src/{source_set}/java/io/github/pkeppeler/deepcharter/Planted.java"])
                self.assertEqual(("true", "true"), (planned["game-java"], planned["build-needed"]))

    def test_a_red_or_missing_compile_or_checks_job_fails_the_required_build_check(self):
        self.assertEqual(0, verdict())
        for name in ("COMPILE", "CHECK_MAIN", "CHECK_GAMETEST"):
            for result in ("failure", "cancelled", "skipped"):
                with self.subTest(f"{name} {result}"):
                    self.assertNotEqual(0, verdict(**{name: result}))
        # `verdict` sets each result itself: only this line says which job CHECK_MAIN is. test_build_shards.py pins the gametest one.
        self.assertIn("          CHECK_MAIN: ${{ needs.check-main.result }}\n", job(CI, "build-result"))
        # A run the plan sends no compile job skips all three, and build-checks compiles with the checks.
        skipped = dict.fromkeys(("COMPILE", "CHECK_MAIN", "CHECK_GAMETEST"), "skipped")
        self.assertEqual(0, verdict(GAME_JAVA="false", **skipped))
        gate = (REPO / "tools/lib/ci-gate.sh").read_text()
        self.assertRegex(gate, r"(?m)^REQUIRED_CHECKS=\((?:.* )?build(?: .*)?\)$")

    def test_a_build_without_the_compile_job_compiles_with_the_checks_itself(self):
        # The plan skips the compile job when no game Java changed and the cache is warm; build-checks' `build` then compiles.
        words = gradle_calls(CI)["checks"]
        self.assertEqual("build", words[0])
        self.assertEqual([], compiles_left_out(words), "build-checks must compile what it is not handed")
        for task in ("compileJava", "compileClientJava", ":compileGametestJava", "gametestClasses"):
            self.assertEqual([task], compiles_left_out([*words, "-x", task]))

    def test_only_the_compile_jobs_the_shards_wait_for_leave_the_checks_out(self):
        named = subprocess.run(["git", "grep", "-l", FLAG, "--", ":!docs/"], cwd=REPO, env=git_env.clean_env(REPO),
                               capture_output=True, text=True, check=False)
        self.assertEqual(set(), set(named.stdout.split()) - MAY_NAME, "only the compile jobs may compile without Error Prone")
        self.assertEqual(2, len(re.findall(rf"^        run: .* -P{FLAG}=true$", job(CLIENT, "compile"), re.M)), "both calls of client-compile, or neither")
        self.assertEqual(2, len(re.findall(rf"-P{FLAG}\b", CLIENT)), "no other job of client-tests.yml")

    def test_no_other_workflow_takes_the_unchecked_classes(self):
        for artifact, workflow in (("compiled-client", "client-tests.yml"), ("compiled-ci", "ci.yml")):
            with self.subTest(artifact):
                takers = [path.name for path in (REPO / ".github/workflows").glob("*.yml") if artifact in path.read_text()]
                self.assertEqual([workflow], takers)

    def test_the_compile_jobs_read_the_seeded_gradle_cache_and_no_other_job_saves_one_on_main(self):
        # setup-gradle prefers an entry of the same job id, however old, to the newest one: the seed's id is `build` (#2686).
        seed = (REPO / ".github/workflows/cache-seed.yml").read_text()
        self.assertIn("uses: ./.ci-actions/gradle/setup-gradle\n", job(seed, "build"))
        evidence = (REPO / ".github/workflows/record-evidence.yml").read_text()
        for name, workflow in (("ci.yml", CI), ("client-tests.yml", CLIENT), ("record-evidence.yml", evidence)):
            with self.subTest(name):
                step = next(s for s in re.split(r"^(?=      - )", job(workflow, "compile"), flags=re.M) if "uses: ./.ci-actions/gradle/setup-gradle\n" in s)
                self.assertRegex(step, r"(?m)^          GRADLE_BUILD_ACTION_CACHE_KEY_JOB: build$")
        for key in CHECKS:
            # Read the compile job's entry and save none: a save under its key would race it, and one of their own would age.
            with self.subTest(key):
                self.assertRegex(job(CI, key), r"(?m)^          GRADLE_BUILD_ACTION_CACHE_KEY_JOB: build$")
                self.assertRegex(job(CI, key), r"(?m)^          cache-read-only: true$")
        self.assertIn("workflow_dispatch", evidence)
        self.assertRegex(job(evidence, "compile"), r"(?m)^          cache-read-only: \$\{\{ github\.ref == 'refs/heads/main' \}\}$")

    def test_the_build_leaves_the_checks_out_for_the_flag_alone_and_keys_its_classes_apart(self):
        # Only `true` leaves them out: `=false`, or an empty property from the environment, fails the build.
        self.assertTrue(f"""val {FLAG} = when (val value = providers.gradleProperty("{FLAG}").orNull) {{
	null -> false
	"true" -> true
	else -> throw GradleException(""" in BUILD, "the flag takes `true` alone")
        self.assertEqual([], loosened(BUILD, SCRIPTS))
        block = BUILD.split(FLAG_BLOCK, 1)[1].split("\n	}\n", 1)[0]
        # Without this input, a later compile with the checks could take the unchecked classes from the build cache.
        self.assertIn(f'inputs.property("{FLAG}", true)', block)
        # With it, the class files are byte for byte those of a compile with the checks.
        self.assertIn('options.compilerArgs.add("-XDcompilePolicy=simple")', block)
        for check in ('"-Werror"', 'check("NullAway", CheckSeverity.ERROR)'):
            self.assertIn(check, BUILD)

    def test_every_form_that_turns_the_checks_off_fails(self):
        block = "	options.errorprone {\n"
        self.assertEqual(1, BUILD.count(block))
        for form in ("isEnabled.set(false)", "isEnabled = false", "enabled = false", "enabled.set(false)", "enabled.value(false)", "setEnabled(false)",
                     "disableAllChecks = true", "disableAllChecks.set(true)", "allErrorsAsWarnings = true", 'check("NullAway", CheckSeverity.OFF)',
                     'disable("NullAway")'):
            with self.subTest(form):
                self.assertNotEqual([], loosened(BUILD.replace(block, f"{block}		{form}\n"), SCRIPTS), "inside the shared block")
                one_task = f'\ntasks.named<JavaCompile>("compileJava") {{ options.errorprone {{ {form} }} }}\n'
                self.assertNotEqual([], loosened(BUILD + one_task, SCRIPTS), "for one task")
        self.assertNotEqual([], loosened(BUILD + "\ntasks.compileJava { options.errorprone.isEnabled.set(false) }\n", SCRIPTS))
        self.assertNotEqual([], loosened(BUILD, {"gradle/x.gradle.kts": "options.errorprone { }"}))
        self.assertNotEqual([], loosened(BUILD.replace("	if (skipErrorProne) {", "	if (true) {"), SCRIPTS))


if __name__ == "__main__":
    unittest.main()
