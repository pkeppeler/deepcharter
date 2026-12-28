"""The build's shard matrix in .github/workflows/ci.yml must cover shards 1..N of the N the jobs pass to -PgametestShard, or a server
GameTest class in a missing shard would never run, and the aggregate must keep the one `build` name the merge gate requires (#1327,
ADR 0111). The selection itself is tested in server_shard_gate_check.py; this checks the workflow that calls it."""
import itertools
import os
import re
import subprocess
import unittest
from pathlib import Path

from build_jobs_gate_check import gradle_calls

REPO = Path(__file__).resolve().parents[2]
WORKFLOW = (REPO / ".github/workflows/ci.yml").read_text()
# The step that hands a job's merged main sha to the aggregate, with the job's suffix.
UPLOAD = """      - uses: ./.github/actions/upload-merged-main
        with:
          main-sha: ${{{{ steps.merge.outputs.main-sha }}}}
          name: {}
"""


def job(key: str) -> str:
    match = re.search(rf"^  {re.escape(key)}:\n(.*?)(?=^  \S|\Z)", WORKFLOW, re.M | re.S)
    assert match, f"ci.yml has no {key} job"
    return match[1]


def aggregate_script(key: str) -> str:
    """The run script of an aggregate's first step, the one that judges the other jobs' results."""
    lines = job(key).split("        run: |\n", 1)[1].splitlines()
    return "\n".join(line[10:] for line in itertools.takewhile(lambda line: line.startswith("          "), lines)) + "\n"


def passes(script: str, env: dict[str, str]) -> bool:
    return subprocess.run(["bash", "-e", "-c", script], env={**os.environ, **env}, capture_output=True, check=False).returncode == 0


# Each job that takes the compile job's output, its second try, the output of ci-stalls that starts it, its matrix, and the name its
# results have in its aggregate's script, with that aggregate.
SECOND_TRIES = (
    ("build", "build-again", "shards", "shard", "SHARDS", "build-result"),
    ("checks", "checks-again", "checks", None, "CHECKS", "build-result"),
    ("check-gametest", "check-gametest-again", "gametest", None, "CHECK_GAMETEST", "build-result"),
    ("style", "style-again", "style", None, "STYLE", "build-result"),
    ("health", "health-again", "health", None, "HEALTH", "build-result"),
    ("tool-gates", "tool-gates-again", "gates", "part", "GATES", "tool-tests"),
)


class BuildShardWorkflowTest(unittest.TestCase):
    def test_the_matrix_is_the_plans_and_the_plan_gets_the_full_count(self):
        # The plan job (tools/ci_affected.py) lists the shards a run takes: every shard from one to BUILD_SHARDS for a full run, fewer for
        # the PR tier. test_ci_budget.py checks BUILD_SHARDS against the weights.
        self.assertIn("shard: ${{ fromJSON(needs.plan.outputs.server-matrix) }}", job("build"))
        self.assertIn('--server-shards "$BUILD_SHARDS"', job("plan"))
        self.assertRegex(WORKFLOW, r"(?m)^\s+BUILD_SHARDS: \d+\s*$")

    def test_a_shard_takes_the_plans_count_and_classes_and_runs_only_when_there_are_some(self):
        shard = job("build")
        self.assertIn("needs: [setup, plan, compile]", shard)
        self.assertIn("needs.plan.outputs.server-count != '0'", shard)
        self.assertIn("SHARD: ${{ matrix.shard }}/${{ needs.plan.outputs.server-count }}", shard)
        self.assertIn('-PgametestClasses=$CLASSES', shard)

    def test_each_shard_runs_its_share_of_the_server_suite_only(self):
        shard = job("build")
        self.assertIn("name: build-shard ${{ matrix.shard }}\n", shard)
        self.assertIn('tools/ci-gradle-resolve.sh runGameTest "${args[@]}"', shard)
        self.assertIn('args=("-PgametestShard=$SHARD")', shard)
        self.assertIn("fail-fast: false", shard)

    def test_the_checks_job_dry_runs_the_client_run_tasks(self):
        checks = job("checks")
        self.assertIn("name: build-checks\n", checks)
        self.assertIn("--dry-run --configuration-cache", checks)

    def test_the_checks_jobs_run_the_whole_build_but_the_server_gametests_between_them(self):
        # #2020, #2524: what build-checks leaves out (besides the shards' runGameTest) is exactly what the other two run, so no check task
        # is dropped by the split. build_jobs_gate_check.py holds the calls to Gradle's own task graph; this needs no Gradle.
        calls = gradle_calls(WORKFLOW)
        left_out = [*calls["build"], *calls["style"], *calls["health"]]
        self.assertEqual(["build", *(word for task in left_out for word in ("-x", task))], calls["checks"])
        self.assertIn("name: build-style\n", job("style"))
        self.assertIn("name: build-health\n", job("health"))

    def test_a_gradle_call_that_does_not_run_as_written_fails(self):
        run = "      - run: tools/ci-gradle-resolve.sh checkstyleGametest spotlessCheck ${{ steps.compiled.outputs.skip }}\n"
        checks = "-x buildHealth ${{ steps.compiled.outputs.skip }}"
        shard = '          tools/ci-gradle-resolve.sh runGameTest "${args[@]}" $SKIP_COMPILE\n'
        plants = {
            "a task left out after the variable": (checks, checks + " -x checkLang"),
            "a task left out after the shard's variable": (shard, shard.replace("\n", " -x runGameTest\n")),
            "a commented-out call": (run, run.replace("- run", "# - run")),
            "a commented-out shard call": (shard, shard.replace("tools/", "# tools/")),
            "a step that never runs": (run, run + "        if: false\n"),
            "a step that never runs, its key first": (run, "      - if: false\n" + run.replace("- run", "  run")),
            "a step that may fail": (run, run + "        continue-on-error: true\n"),
            "a job that may fail": ("    name: build-style\n    needs: [setup, plan, compile]\n", "    name: build-style\n    continue-on-error: true\n    needs: [setup, plan, compile]\n"),
            "a call made twice": (run, run + run),
        }
        for name, (old, new) in plants.items():
            with self.subTest(name):
                self.assertEqual(1, WORKFLOW.count(old), "the plant's line is not in ci.yml")
                with self.assertRaises(AssertionError):
                    gradle_calls(WORKFLOW.replace(old, new))

    def test_the_other_checks_jobs_are_selected_and_skipped_as_build_checks_is(self):
        def condition(key: str) -> str:
            return re.search(r"^    if: (.*)$", job(key), re.M)[1]

        for key in ("style", "health"):
            with self.subTest(key):
                self.assertEqual(condition("checks"), condition(key))
                self.assertIn("needs: [setup, plan, compile]\n", job(key))
                # Only build-checks saves the Gradle cache for the PR's later pushes; two writers would race for it.
                self.assertIn("cache-read-only: true", job(key))

    def test_the_gate_checks_run_once_in_the_tool_gates_job(self):
        self.assertEqual(WORKFLOW.count("tools/tests/gate_checks.py"), 1)
        self.assertIn("tools/tests/gate_checks.py", job("tool-gates"))

    def test_the_shards_and_the_checks_job_download_what_the_compile_job_built(self):
        self.assertIn("name: compile\n", job("compile"))
        self.assertIn("name: compiled-ci", job("compile"))
        for key in ("build", "checks", "style", "health"):
            with self.subTest(key):
                self.assertRegex(job(key), r"needs: \[setup, (plan, )?compile\]\n")
                self.assertIn("name: compiled-ci", job(key))

    def test_the_shards_run_at_most_6_at_once_so_a_full_run_leaves_runners_for_other_prs(self):
        self.assertIn("max-parallel: 6", job("build"))

    def test_every_job_that_tests_uploads_the_main_sha_it_merged(self):
        for key, suffix in (("build", "${{ matrix.shard }}"), ("checks", "checks"), ("style", "style"), ("health", "health"),
                            ("check-main", "check-main"), ("check-gametest", "check-gametest")):
            with self.subTest(key):
                self.assertIn(UPLOAD.format(suffix), job(key))

    def test_the_upload_action_names_the_file_and_artifact_and_survives_a_rerun(self):
        action = (REPO / ".github/actions/upload-merged-main/action.yml").read_text()
        self.assertIn('"$RUNNER_TEMP/main-sha-$FILE"', action)
        self.assertIn("FILE: ${{ inputs.file || inputs.name }}", action)
        self.assertIn("name: ${{ inputs.artifact || format('merged-main-{0}', inputs.name) }}", action)
        self.assertIn("path: ${{ runner.temp }}/main-sha-${{ inputs.file || inputs.name }}", action)
        # upload-artifact v4+ rejects a name already used in the run, so a re-run job would fail before its tests.
        self.assertIn("overwrite: true", action)

    def test_the_aggregate_is_build_needs_every_job_and_runs_after_a_failure(self):
        aggregate = job("build-result")
        self.assertIn("name: build\n", aggregate)
        self.assertIn("needs: [plan, compile, check-main, check-gametest, build, checks, style, health, ci-stalls, build-again, checks-again, "
                      "check-gametest-again, style-again, health-again]", aggregate)
        self.assertIn("needs.plan.result", aggregate)
        self.assertIn("always()", aggregate)
        self.assertIn("needs.compile.result", aggregate)
        self.assertIn("needs.build.result", aggregate)
        self.assertIn("needs.checks.result", aggregate)
        self.assertIn("needs.health.result", aggregate)
        self.assertIn("needs.style.result", aggregate)
        self.assertIn('! ok "$STYLE" $checks_skippable', aggregate)
        self.assertIn('! ok "$HEALTH" $checks_skippable', aggregate)

    def test_a_stalled_jobs_second_try_runs_the_same_steps_under_the_same_name_once(self):
        # #2697, ADR 0303: the merge gate judges a check name by its newest run, so the second try must carry the first one's name.
        for key, again, output, matrix, kind, aggregate in SECOND_TRIES:
            with self.subTest(key):
                first, second = job(key), job(again)
                self.assertEqual(re.search(r"^    name: .*$", first, re.M)[0], re.search(r"^    name: .*$", second, re.M)[0])
                anchor = re.search(r"^    steps: &([\w-]+)$", first, re.M)[1]
                self.assertIn(f"    steps: *{anchor}\n", second)
                self.assertEqual(1, WORKFLOW.count(f"*{anchor}\n"), "one second try, never a third")
                self.assertNotIn("continue-on-error", second, "a second try that failed would pass")
                # What the shared steps read of the jobs before them.
                self.assertIn("    needs: [setup, plan, compile, ci-stalls]\n", second)
                self.assertIn(f"if: ${{{{ !cancelled() && needs.ci-stalls.outputs.{output} != '' }}}}\n", second)
                if matrix:
                    self.assertIn(f"        {matrix}: ${{{{ fromJSON(needs.ci-stalls.outputs.{output}) }}}}\n", second)
                name = re.search(r"^    name: ([\w-]+)", first, re.M)[1]
                self.assertIn(f"      {output}: ${{{{ steps.stalled.outputs.{name} }}}}\n", job("ci-stalls"))
                # The aggregate reads each try's own result: with the first one's under both names, a second try never counts.
                self.assertIn(f"          {kind}: ${{{{ needs.{key}.result }}}}\n", job(aggregate))
                self.assertIn(f"          {kind}_AGAIN: ${{{{ needs.{again}.result }}}}\n", job(aggregate))

    def test_the_stalls_job_starts_only_when_a_covered_job_failed(self):
        stalls = job("ci-stalls")
        self.assertIn("needs: [setup, plan, compile, check-main, check-gametest, build, checks, style, health, tool-gates, tool-part]\n", stalls)
        self.assertIn("!cancelled() && needs.plan.result == 'success' && needs.tool-part.result == 'success'", stalls)
        self.assertIn("&& (needs.compile.result == 'success' || needs.compile.result == 'skipped')", stalls)
        # compile-checks-main downloads nothing and gets no second try: when it fails the run is red, and no other job should get one.
        self.assertIn("&& (needs.check-main.result == 'success' || needs.check-main.result == 'skipped')", stalls)
        self.assertIn("&& (contains(needs.*.result, 'failure') || contains(needs.*.result, 'cancelled')) }}", stalls)
        self.assertIn("      actions: read\n", stalls)
        self.assertIn('tools/ci_stalled.py ci "$COUNT"', stalls)

    def test_the_aggregate_takes_a_stalled_jobs_second_try_and_nothing_else(self):
        script = aggregate_script("build-result")
        green = {"PLAN": "success", "COMPILE": "success", "COUNT": "30", "NEEDED": "true", "FULL": "true", "WARM": "true", "GAME_JAVA": "false",
                 "CHECK_MAIN": "success", "STALLED": "", **{kind + end: result for kind in ("SHARDS", "CHECKS", "CHECK_GAMETEST", "STYLE", "HEALTH") for end, result in (("", "success"), ("_AGAIN", "skipped"))}}
        self.assertTrue(passes(script, green))
        self.assertFalse(passes(script, {**green, "PLAN": "failure"}))
        for kind, first, again, stalled in itertools.product(
                ("SHARDS", "CHECKS", "CHECK_GAMETEST", "STYLE", "HEALTH"), ("failure", "cancelled"), ("success", "failure", "cancelled", "skipped"), ("", "build-shard 14")):
            env = {kind: first, f"{kind}_AGAIN": again, "STALLED": stalled}
            with self.subTest(**env):
                self.assertEqual(stalled != "" and again == "success", passes(script, {**green, **env}))
        # Two kinds stalled: both second tries must pass.
        both = {**green, "STALLED": "build-shard 14, build-style", "SHARDS": "cancelled", "SHARDS_AGAIN": "success", "STYLE": "cancelled"}
        self.assertFalse(passes(script, {**both, "STYLE_AGAIN": "failure"}))
        self.assertTrue(passes(script, {**both, "STYLE_AGAIN": "success"}))

    def test_the_aggregate_records_the_agreed_main_sha_without_merging(self):
        aggregate = job("build-result")
        self.assertIn("pattern: merged-main-*", aggregate)
        self.assertIn("merge-multiple: true", aggregate)
        self.assertIn('.ci-main/tools/ci-shard-main.sh "$RUNNER_TEMP/shard-main" "$COUNT"', aggregate)
        self.assertIn("main-sha-$other", aggregate)
        self.assertIn("for other in checks style health compile check-main check-gametest", aggregate)
        self.assertIn("main-sha-plan", aggregate)
        self.assertNotIn("merge-main", aggregate.replace("merged-main", ""), "the aggregate must not merge main itself")

    def test_the_aggregate_says_which_tier_ran(self):
        aggregate = job("build-result")
        self.assertIn("::notice title=ci-tier::", aggregate)
        self.assertIn("needs.plan.outputs.server-full", aggregate)
        # A skipped shard job is a pass only when the plan selected none.
        self.assertIn('shards_skippable=false', aggregate)
        self.assertIn("::notice title=ci-gradle::skipped", aggregate)

    def test_the_plan_merges_main_and_hands_its_sha_to_the_aggregate(self):
        plan = job("plan")
        self.assertIn("name: ci-plan\n", plan)
        self.assertIn("name: plan\n", plan)
        self.assertIn("tools/ci_affected.py", plan)

    def test_the_compile_job_hands_its_merged_main_to_the_aggregate_too(self):
        self.assertIn("name: compile\n", job("compile").split("upload-merged-main")[1])
        self.assertIn("main-sha-$other", job("build-result"))
        self.assertIn("for other in checks style health compile check-main check-gametest", job("build-result"))

    def test_a_push_that_changes_nothing_gradle_reads_runs_no_gradle_job(self):
        for key in ("checks", "style", "health", "build"):
            with self.subTest(key):
                self.assertIn("needs.plan.outputs.build-needed", WORKFLOW[WORKFLOW.index(f"\n  {key}:"):])
        self.assertIn("needs.plan.outputs.build-needed == 'true'", job("checks"))
        self.assertIn("needs.plan.outputs.build-needed == 'true'", job("style"))
        self.assertIn("needs.plan.outputs.build-needed == 'true'", job("health"))
        self.assertIn("needs.plan.outputs.build-needed == 'true'", job("tool-gates"))
        # A job without the compile job's output compiles for itself, and the compile job runs only for a full run.
        self.assertIn("needs.plan.outputs.server-full == 'true'", job("compile"))
        for key in ("build", "checks", "style", "health", "tool-gates"):
            with self.subTest(key):
                self.assertIn("if: needs.compile.result == 'success'", job(key))

    def test_a_push_that_changes_game_java_sends_the_run_through_the_compile_job(self):
        # #2020, ADR 0176: a self-compile of a game-Java change misses the build cache, and build-checks ran out of its five minutes on it.
        self.assertIn("game-java: ${{ steps.plan.outputs.game-java }}", job("plan"))
        self.assertIn("needs.plan.outputs.game-java == 'true'", job("compile"))
        aggregate = job("build-result")
        self.assertIn("GAME_JAVA: ${{ needs.plan.outputs.game-java }}", aggregate)
        # The aggregate fails a run whose plan needed the compile job and skipped it.
        self.assertIn('[ "$WARM" = true ] && [ "$GAME_JAVA" != true ]', aggregate)

    def test_a_cold_gradle_cache_sends_the_run_through_the_compile_job(self):
        # A PR-tier job that compiled for itself from nothing would not fit its five minutes (ADR 0116): the plan looks up the seed's marker.
        plan = job("plan")
        self.assertIn("lookup-only: true", plan)
        self.assertIn("deepcharter-seed-marker-v1-", plan)
        self.assertIn("cache-warm: ${{ steps.seeded.outputs.cache-matched-key != '' }}", plan)
        self.assertIn("needs.plan.outputs.cache-warm != 'true'", job("compile"))
        seed = (REPO / ".github/workflows/cache-seed.yml").read_text()
        self.assertIn("key: deepcharter-seed-marker-v1-${{ github.sha }}", seed)
        self.assertIn('WARM: ${{ needs.plan.outputs.cache-warm }}', job("build-result"))

    def test_no_other_job_is_named_build(self):
        self.assertEqual(re.findall(r"^    name: build$", WORKFLOW, re.M), ["    name: build"])


if __name__ == "__main__":
    unittest.main()
