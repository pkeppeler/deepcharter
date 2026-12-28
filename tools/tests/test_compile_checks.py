"""client-compile (client-tests.yml) compiles with -PskipErrorProne=true, so Error Prone and NullAway must run on the same tree somewhere the
merge gate requires (#2681, ADR 0128): in the `compile` job of ci.yml, or in the jobs that compile for themselves when the plan skips it.
This fails when that stops, or when the flag reaches another compile.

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
MAY_NAME = {"build.gradle.kts", ".github/workflows/client-tests.yml", "tools/tests/test_compile_checks.py", "tools/tests/test_client_shards.py"}
CHECKED_COMPILE = "      - run: tools/ci-gradle-resolve.sh classes clientClasses gametestClasses\n"
FLAG_BLOCK = """	if (skipErrorProne) {
		options.errorprone.enabled = false
"""


def job(workflow: str, key: str) -> str:
    match = re.search(rf"^  {re.escape(key)}:\n(.*?)(?=^  \S|\Z)", workflow, re.M | re.S)
    assert match, f"no {key} job"
    return match[1]


def unchecked(ci: str) -> list[str]:
    """Why this ci.yml text does not check every source set with Error Prone in jobs that `build` needs."""
    found = []
    compile_job = job(ci, "compile")
    steps = [step for step in re.split(r"^(?=      - )", compile_job, flags=re.M) if CHECKED_COMPILE in step]
    if len(steps) != 1:
        found.append("the compile job does not compile the three source sets in one plain call")
    elif re.findall(r"^        ([\w-]+):", steps[0], re.M):
        found.append("the compile job's Gradle step has a key beside `run`: it might not run, or might not fail")
    if "continue-on-error" in compile_job:
        found.append("the compile job has a continue-on-error")
    condition = re.search(r"^    if: (.*)$", compile_job, re.M)
    if not condition or "needs.plan.outputs.game-java == 'true'" not in condition[1]:
        found.append("the compile job does not run for every change to game Java")
    if FLAG in ci or re.search(r"errorprone", ci, re.I):
        found.append("ci.yml names Error Prone or the flag that leaves it out")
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
    env = {"PLAN": "success", "COMPILE": "success", "SHARDS": "success", "CHECKS": "success", "STYLE": "success", "HEALTH": "success",
           "COUNT": "3", "NEEDED": "true", "FULL": "false", "WARM": "true", "GAME_JAVA": "true", "PATH": "/usr/bin:/bin", **results}
    body = "\n".join(line[10:] for line in script.splitlines())
    return subprocess.run(["bash", "-c", body], env=env, capture_output=True, text=True, check=False).returncode


class CompileChecksTest(unittest.TestCase):
    def test_ci_checks_every_source_set_of_a_game_java_change(self):
        self.assertEqual([], unchecked(CI), "client-compile leaves Error Prone out because ci.yml runs it (ADR 0128): keep it there, or "
                         "drop -PskipErrorProne=true from client-tests.yml")

    def test_a_ci_that_stops_checking_fails(self):
        condition = re.search(r"^    if: .*game-java == 'true'.*$", job(CI, "compile"), re.M)[0]
        plants = {
            "the flag": (CHECKED_COMPILE, CHECKED_COMPILE.replace("\n", f" -P{FLAG}=true\n")),
            "a source set left out": (CHECKED_COMPILE, CHECKED_COMPILE.replace(" gametestClasses", "")),
            "a commented-out call": (CHECKED_COMPILE, CHECKED_COMPILE.replace("- run", "# - run")),
            "a step that never runs": (CHECKED_COMPILE, CHECKED_COMPILE + "        if: false\n"),
            "a step that may fail": (CHECKED_COMPILE, CHECKED_COMPILE + "        continue-on-error: true\n"),
            "a job that may fail": ("    name: compile\n", "    name: compile\n    continue-on-error: true\n"),
            "a job that game Java does not start": (condition, condition.replace("game-java", "server-full")),
            "the property in the environment": ("\njobs:\n", f"\nenv:\n  ORG_GRADLE_PROJECT_{FLAG}: 1\njobs:\n"),
        }
        for name, (old, new) in plants.items():
            with self.subTest(name):
                self.assertIn(old, CI)
                self.assertNotEqual([], unchecked(CI.replace(old, new)))

    def test_every_change_to_java_is_checked_whatever_the_tier(self):
        for source_set in ("main", "client", "gametest"):
            with self.subTest(source_set):
                planned = plan([f"src/{source_set}/java/io/github/pkeppeler/deepcharter/Planted.java"])
                self.assertEqual(("true", "true"), (planned["game-java"], planned["build-needed"]))

    def test_a_red_or_missing_compile_job_fails_the_required_build_check(self):
        self.assertEqual(0, verdict())
        for result in ("failure", "cancelled", "skipped"):
            with self.subTest(result):
                self.assertNotEqual(0, verdict(COMPILE=result))
        gate = (REPO / "tools/lib/ci-gate.sh").read_text()
        self.assertRegex(gate, r"(?m)^REQUIRED_CHECKS=\((?:.* )?build(?: .*)?\)$")

    def test_a_build_without_the_compile_job_compiles_with_the_checks_itself(self):
        # The plan skips the compile job when no game Java changed and the cache is warm; build-checks' `build` then compiles.
        words = gradle_calls(CI)["checks"]
        self.assertEqual("build", words[0])
        self.assertEqual([], compiles_left_out(words), "build-checks must compile what it is not handed")
        for task in ("compileJava", "compileClientJava", ":compileGametestJava", "gametestClasses"):
            self.assertEqual([task], compiles_left_out([*words, "-x", task]))

    def test_only_client_compile_leaves_the_checks_out(self):
        named = subprocess.run(["git", "grep", "-l", FLAG, "--", ":!docs/"], cwd=REPO, env=git_env.clean_env(REPO),
                               capture_output=True, text=True, check=False)
        self.assertEqual(set(), set(named.stdout.split()) - MAY_NAME, "only client-compile may compile without Error Prone")
        self.assertEqual(2, len(re.findall(rf"^        run: .* -P{FLAG}=true$", job(CLIENT, "compile"), re.M)), "both calls of client-compile, or neither")
        self.assertEqual(2, len(re.findall(rf"-P{FLAG}\b", CLIENT)), "no other job of client-tests.yml")

    def test_no_other_workflow_takes_the_unchecked_classes(self):
        takers = [path.name for path in (REPO / ".github/workflows").glob("*.yml") if "compiled-client" in path.read_text()]
        self.assertEqual(["client-tests.yml"], takers)

    def test_the_compile_jobs_read_the_seeded_gradle_cache_and_no_other_job_saves_one_on_main(self):
        # setup-gradle prefers an entry of the same job id, however old, to the newest one: the seed's id is `build` (#2686).
        seed = (REPO / ".github/workflows/cache-seed.yml").read_text()
        self.assertIn("setup-gradle@", job(seed, "build"))
        evidence = (REPO / ".github/workflows/record-evidence.yml").read_text()
        for name, workflow in (("ci.yml", CI), ("client-tests.yml", CLIENT), ("record-evidence.yml", evidence)):
            with self.subTest(name):
                step = next(s for s in re.split(r"^(?=      - )", job(workflow, "compile"), flags=re.M) if "uses: gradle/actions/setup-gradle@" in s)
                self.assertRegex(step, r"(?m)^          GRADLE_BUILD_ACTION_CACHE_KEY_JOB: build$")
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
