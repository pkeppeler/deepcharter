"""The build's shard matrix in .github/workflows/ci.yml must cover shards 1..N of the N the jobs pass to -PgametestShard, or a server
GameTest class in a missing shard would never run, and the aggregate must keep the one `build` name the merge gate requires (#1327,
ADR 0111). The selection itself is tested in server_shard_gate_check.py; this checks the workflow that calls it."""
import re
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
            "a job that may fail": ("    name: build-style\n", "    name: build-style\n    continue-on-error: true\n"),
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
        self.assertIn("needs: [plan, compile, check-main, check-gametest, build, checks, style, health]", aggregate)
        self.assertIn("needs.plan.result", aggregate)
        self.assertIn("always()", aggregate)
        self.assertIn("needs.compile.result", aggregate)
        self.assertIn("needs.build.result", aggregate)
        self.assertIn("needs.checks.result", aggregate)
        self.assertIn("needs.health.result", aggregate)
        self.assertIn("needs.style.result", aggregate)
        self.assertIn('! ok "$STYLE" $checks_skippable', aggregate)
        self.assertIn('! ok "$HEALTH" $checks_skippable', aggregate)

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
