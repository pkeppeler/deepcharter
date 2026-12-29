"""The client suite's shard matrix in .github/workflows/client-tests.yml must cover shards 1..N of the N the jobs pass to
-PclientShard, or a class in a missing shard would never run (#1079). The selection itself is tested in
client_filter_gate_check.py; this checks the workflow that calls it."""
import itertools
import os
import re
import subprocess
import unittest
from pathlib import Path

from test_ci_checkout import job_steps

REPO = Path(__file__).resolve().parents[2]
WORKFLOW = (REPO / ".github/workflows/client-tests.yml").read_text()
ACTION = (REPO / ".github/actions/client-gametest/action.yml").read_text()


def job(name: str) -> str:
    match = re.search(rf"^  {name}:\n(.*?)(?=^  \S|\Z)", WORKFLOW, re.M | re.S)
    if match is None:
        raise AssertionError(f"client-tests.yml has no {name} job")
    return match[1]


class ClientShardWorkflowTest(unittest.TestCase):
    def shard_job(self) -> str:
        return job("client-shard")

    def planned(self) -> str:
        """The changes job's compile-planned output: when the compile job runs and the shards take its output."""
        return job("changes").split("compile-planned: >-", 1)[1].split("\n\n", 1)[0].split("    steps:", 1)[0]

    def test_the_matrix_is_the_plans_and_the_plan_gets_the_full_count(self):
        # The changes job (tools/ci_affected.py) lists the shards a run takes: every shard from one to CLIENT_SHARDS for a full run, fewer
        # for the PR tier. test_ci_budget.py checks CLIENT_SHARDS against the weights.
        self.assertIn("shard: ${{ fromJSON(needs.changes.outputs.client-matrix) }}", self.shard_job())
        self.assertIn('--client-shards "$CLIENT_SHARDS"', WORKFLOW)
        self.assertRegex(WORKFLOW, r"(?m)^\s+CLIENT_SHARDS: \d+\s*$")

    def test_a_shard_runs_only_when_the_plan_selected_some_and_takes_its_classes(self):
        job = self.shard_job()
        self.assertIn("needs.changes.outputs.client-count != '0'", job)

    def test_the_job_hands_its_shard_and_the_count_to_the_action(self):
        self.assertIn("client-shard: ${{ matrix.shard }}/${{ needs.changes.outputs.client-count }}", self.shard_job())

    def test_a_stalled_shards_later_tries_run_the_same_steps_under_the_same_name(self):
        # ADR 0303: the merge gate judges a check name by its newest run, so each try must carry the first one's name.
        first, stalls, stalls_again = self.shard_job(), job("client-stalls"), job("client-stalls-again")
        name = "    name: client-gametest-shard ${{ matrix.shard }}\n"
        self.assertIn(name, first)
        self.assertIn("    steps: &shard-steps\n", first)
        for later, decider in (("client-shard-again", "client-stalls"), ("client-shard-third", "client-stalls-again")):
            with self.subTest(later):
                block = job(later)
                self.assertIn(name, block)
                self.assertRegex(block, r"(?m)^    steps: \*shard-steps$")
                self.assertIn(f"shard: ${{{{ fromJSON(needs.{decider}.outputs.again) }}}}", block)
                self.assertIn("    permissions:\n      contents: read\n      actions: read\n", block)
                self.assertIn(f"    needs: [changes, {decider}]\n", block)
                self.assertIn(f"if: ${{{{ !cancelled() && needs.{decider}.outputs.again != '' }}}}", block)
        self.assertEqual(2, WORKFLOW.count("*shard-steps"), "a second and a third try, never a fourth")
        self.assertIn("again: ${{ steps.stalled.outputs.client-gametest-shard }}\n", stalls)
        self.assertIn('tools/ci_stalled.py client "$COUNT" ${SECOND_TRIES:+"$SECOND_TRIES"}', stalls)
        self.assertIn("SECOND_TRIES: ${{ needs.client-stalls.outputs.stalled }}\n", stalls)
        self.assertIn("    name: client-gametest-stalls\n", stalls_again, "the gate drops this name")
        self.assertIn("    steps: *stalls-steps\n", stalls_again)
        self.assertIn("    outputs: *stalls-outputs\n", stalls_again)
        # Neither stalls job runs, so neither takes a runner, unless a shard failed; a cancelled run starts nothing.
        self.assertIn("!cancelled() && (needs.client-shard.result == 'failure' || needs.client-shard.result == 'cancelled')", stalls)
        self.assertIn("&& (needs.compile.result == 'success' || needs.compile.result == 'skipped') }}", stalls,
                      "a failed compile is red: its shards ended for want of the artifact")
        self.assertIn("needs: [changes, client-stalls, client-shard-again]\n", stalls_again)
        self.assertIn("!cancelled() && needs.client-stalls.outputs.again != ''", stalls_again)
        self.assertIn("(needs.client-shard-again.result == 'failure' || needs.client-shard-again.result == 'cancelled') }}", stalls_again)

    def test_a_failed_shard_does_not_cancel_the_others(self):
        self.assertIn("fail-fast: false", self.shard_job())

    def test_the_aggregate_needs_the_shards_and_runs_after_a_failure(self):
        aggregate = re.search(r"^  client-gametest:\n(.*)", WORKFLOW, re.M | re.S)
        self.assertIsNotNone(aggregate, "no client-gametest aggregate job")
        self.assertIn("name: client-gametest\n", aggregate[1])
        self.assertIn("needs: [changes, compile, compile-gate, client-shard, client-stalls, client-shard-again, client-stalls-again, client-shard-third]", aggregate[1])
        self.assertIn("needs.compile.result", aggregate[1])
        self.assertIn("always()", aggregate[1])
        self.assertIn("needs.client-shard.result", aggregate[1])

    def aggregate_job(self) -> str:
        return re.search(r"^  client-gametest:\n(.*)", WORKFLOW, re.M | re.S)[1]

    def test_the_aggregate_records_main_only_when_no_shard_ran(self):
        # With shards, the merge gate reads each shard's own notice (tools/tests/merge-pr.test.sh).
        job = self.aggregate_job()
        env_lines = "COUNT: ${{ needs.changes.outputs.client-count }}\n          MAIN_SHA: ${{ needs.changes.outputs.main-sha }}\n"
        self.assertIn(env_lines, job)
        step = job.split(env_lines, 1)[1]
        script = step.split("run: |\n", 1)[1].splitlines()[0].strip()
        for count, want in (("0", "::notice title=merged-main::abc\n"), ("3", "")):
            env = {**os.environ, "COUNT": count, "MAIN_SHA": "abc"}
            done = subprocess.run(["bash", "-ec", script], env=env, capture_output=True, text=True, check=False)
            self.assertEqual((0, want), (done.returncode, done.stdout))
        self.assertIn("::notice title=ci-tier::", job)
        self.assertNotIn("merge-main", job.replace("merged-main", ""), "the aggregate must not merge main itself")

    def test_a_cold_gradle_cache_sends_the_run_through_the_compile_job(self):
        changes = re.search(r"^  changes:\n(.*?)(?=^  \S|\Z)", WORKFLOW, re.M | re.S)[1]
        self.assertIn("lookup-only: true", changes)
        self.assertIn("cache-warm: ${{ steps.seeded.outputs.cache-matched-key != '' }}", changes)
        self.assertIn("steps.seeded.outputs.cache-matched-key == ''", self.planned())

    def test_a_change_to_game_java_sends_the_run_through_the_compile_job(self):
        # A shard that compiles for itself after such a change misses the build cache and ran out of its five minutes (#1788, ADR 0128).
        changes = re.search(r"^  changes:\n(.*?)(?=^  \S|\Z)", WORKFLOW, re.M | re.S)[1]
        self.assertIn("client-compile: ${{ steps.plan.outputs.client-compile }}", changes)
        self.assertIn("steps.plan.outputs.client-compile == 'true'", self.planned())
        self.assertNotIn("client-full", self.planned(), "client-compile is true for every full run")
        self.assertIn("NEEDS_COMPILE: ${{ needs.changes.outputs.client-compile }}", self.aggregate_job())

    def verdict_script(self) -> str:
        """The run script of the aggregate's first step, the one that judges the compile job, the gate and the shards."""
        step = self.aggregate_job().split("NEEDS_COMPILE:", 1)[1]
        lines = step.split("run: |\n", 1)[1].splitlines()
        body = list(itertools.takewhile(lambda line: line.startswith("          ") or not line.strip(), lines))
        return "\n".join(line[10:] for line in body) + "\n"

    def test_the_aggregate_passes_exactly_the_runs_whose_compile_gate_and_shards_did_their_part(self):
        script = self.verdict_script()
        results = ("success", "skipped", "failure", "cancelled")
        # The later tries of stalled shards (#2670, #2755): (stalled, its second try, stalled twice, its third try).
        one, two = "client-gametest-shard 2", "client-gametest-shard 2, client-gametest-shard 4"
        tries = (("", "skipped", "", "skipped"), ("", "success", "", "success"),
                 *((one, again, "", "skipped") for again in ("success", "failure", "cancelled", "skipped")),
                 # Stalled twice: then green, then a failed test, then stalled a third time (no fourth try: the result is a failure).
                 *((two, "failure", one, third) for third in ("success", "failure", "cancelled", "skipped")))
        for count, needs, warm, compile_result, gate, shards, (stalled, again, twice, third) in itertools.product(
                ("0", "3"), ("true", "false"), ("true", "false"), results, results, results, tries):
            env = {"COUNT": count, "NEEDS_COMPILE": needs, "WARM": warm, "COMPILE": compile_result, "GATE": gate, "SHARDS": shards,
                   "STALLED": stalled, "AGAIN": again, "STALLED_AGAIN": twice, "THIRD": third}
            # A selected run needs its shards green, the gate green or skipped, and the compile job green or skipped by the plan: one the
            # plan needed (client-compile, or a cold cache) must have run.
            compile_ok = compile_result == "success" or compile_result == "skipped" and needs == "false" and warm == "true"
            gate_ok = gate in ("success", "skipped")
            shards_ok = shards == "success" or stalled != "" and again == "success" or twice != "" and third == "success"
            want_pass = count == "0" or compile_ok and gate_ok and shards_ok
            with self.subTest(**env):
                done = subprocess.run(["bash", "-c", script], env={**os.environ, **env}, capture_output=True, text=True, check=False)
                self.assertEqual(want_pass, done.returncode == 0, done.stdout + done.stderr)
                if want_pass:
                    named = count != "0" and shards != "success"
                    self.assertEqual(named, f"held up the set-up of {stalled or 'no shard'};" in done.stdout, "a pass at a later try names the shards")
                    self.assertEqual(named and again != "success", f"of those {twice} twice" in done.stdout)
                    continue
                # Each cause has its own message, the earliest job's first: a failed compile also fails the gate and skips the shards.
                if compile_result == "skipped" and not compile_ok:
                    want = "client-compile was skipped, but the plan needed it"
                elif not compile_ok:
                    want = f"client-compile finished as '{compile_result}'"
                elif not gate_ok:
                    want = f"client-compile-gate finished as '{gate}', so the shards never started"
                else:
                    want = "the client shards finished as"
                self.assertIn(want, done.stdout)
                if want == "the client shards finished as":
                    self.assertIn(f"stalled once: {stalled or 'none'}, their second try: {again}", done.stdout)
                    self.assertIn(f"stalled twice: {twice or 'none'}, their third try: {third}", done.stdout)
                self.assertEqual(1, done.stdout.count("::error::"), "one cause, one message")

    def test_each_shard_uploads_its_own_screenshots(self):
        self.assertIn("name: client-gametest-screenshots${{ inputs.artifact-suffix }}", ACTION)
        self.assertIn("artifact-suffix: -${{ matrix.shard }}", self.shard_job())

    def test_a_shard_runs_at_most_5_minutes_and_the_action_stops_before_that(self):
        # The job's limit kills it with no message; the action's deadline ends the run first, with one (#1574).
        job = self.shard_job()
        self.assertEqual(5, int(re.search(r"timeout-minutes: (\d+)", job)[1]))
        deadline = int(re.search(r"^\s+job_deadline=(\d+)$", ACTION, re.M)[1])
        self.assertLess(deadline + 15, 5 * 60, "the deadline counts from the job's start (tools/tests/test_ci_budget.py); 15 s of post steps inside the limit")
        self.assertIn("JOB_START", job, "the shard records the job's start in its first step")

    def test_the_compile_job_the_gate_and_the_shards_follow_one_plan(self):
        planned = self.planned()
        for needed in ("steps.decide.outputs.run == 'true'", "steps.plan.outputs.client-count != '0'"):
            self.assertIn(needed, planned)
        self.assertIn("if: needs.changes.outputs.compile-planned == 'true'\n", job("compile"))
        self.assertIn("if: needs.changes.outputs.compile-planned == 'true'\n", job("compile-gate"))
        self.assertIn("compiled-job: ${{ needs.changes.outputs.compile-planned == 'true' && 'client-compile' || '' }}", self.shard_job())

    def test_the_gate_releases_the_shards_when_the_compile_jobs_first_step_ends(self):
        # The shards set up while the gametest source set compiles (#1801); started with the compile job, they would idle in their
        # own five minutes (ADR 0115).
        gate = job("compile-gate")
        self.assertIn("name: client-compile-gate\n", gate)
        waited = re.search(r'tools/ci_await.py step client-compile "([^"]+)" --timeout (\d+) --delay (\d+)', gate)
        self.assertIsNotNone(waited, "the gate waits on a step of client-compile")
        self.assertIn(f"- name: {waited[1]}\n        run: tools/ci-gradle-resolve.sh classes clientClasses", job("compile"),
                      "the gate's step is the compile job's main-and-client step, its first Gradle call")
        self.assertIn("- name: Compile gametest\n        run: ./gradlew gametestClasses -PskipErrorProne=true\n", job("compile"))
        # About 20 s of setup and 5 s of teardown around the wait and the delay, with a margin of 30 s or more before the limit kills
        # the job without ci_await.py's message.
        self.assertLessEqual(20 + int(waited[2]) + int(waited[3]) + 5, 5 * 60 - 30, "the wait and the delay fit the gate's five minutes")
        self.assertIn("needs: [changes, compile-gate]", self.shard_job())
        self.assertIn("needs.compile-gate.result == 'success' || needs.compile-gate.result == 'skipped'", self.shard_job())

    def test_the_gate_runs_the_merged_tree_not_the_bare_head(self):
        # A branch cut before tools/ci_await.py existed has none at its head, and its gate failed every client run (#1826). The gate
        # runs the tree the compile job and the shards run: the PR head with the run's pinned main merged in, before any tool.
        gate = job("compile-gate")
        steps = job_steps(WORKFLOW)
        merge = next(step for step in steps["compile-gate"] if "MERGE_MAIN_PIN:" in step)
        self.assertIn("MAIN_SHA: ${{ needs.changes.outputs.main-sha }}", merge)
        for other in ("compile", "client-shard"):
            self.assertIn(merge, steps[other], f"{other} merges the same way")
        # The checkout steps are aliases of the first job's.
        checkout, after = "".join(job_steps(WORKFLOW)["compile-gate"]).split(merge, 1)
        self.assertIn("fetch-depth: 0", checkout, "the merge needs the history")
        self.assertIn("filter: blob:none", checkout, "the history without every blob, as the other jobs fetch it")
        self.assertNotIn("sparse-checkout", checkout)
        self.assertEqual(["pkill -KILL '^git' || true"], re.findall(r"(?m)^ +run: (.*)$", checkout), "nothing but the kill step runs before the merge")
        self.assertIn("tools/ci_await.py step", after)

    def test_the_jobs_that_watch_the_compile_job_may_read_actions_and_nothing_else_gains(self):
        for name in ("compile-gate", "client-shard", "client-stalls", "client-shard-again", "client-shard-third"):
            with self.subTest(job=name):
                self.assertIn("    permissions:\n      contents: read\n      actions: read\n", job(name))
        self.assertIn("permissions:\n  contents: read\n", WORKFLOW)

    def test_a_shard_resolves_before_it_waits_for_the_compiled_build_and_leaves_the_cache_to_the_compile_job(self):
        self.assertIn("compiled-artifact: compiled-client", self.shard_job())
        self.assertIn('gradle-cache-read-only: "true"', self.shard_job())
        order = ["- name: Resolve dependencies while the compile job runs", "tools/ci_await.py artifact", "uses: ./.github/actions/download-compiled",
                 "- name: Client GameTests"]
        positions = [ACTION.index(step) for step in order]
        self.assertEqual(sorted(positions), positions, "resolve, wait, download, run")
        self.assertIn('--project-cache-dir "$RUNNER_TEMP/resolve-project-cache"', ACTION,
                      "the early resolve writes nothing the artifact's .gradle/ unpacks over")
        self.assertIn("SKIP_COMPILE: ${{ steps.compiled.outputs.skip || inputs.skip-compile }}", ACTION)
        self.assertIn("-Dorg.gradle.daemon.registry.base=$RUNNER_TEMP/daemon-registry", ACTION,
                      "the artifact's daemon registry must not hide the resolve's warm daemon")

    def test_the_shards_run_at_most_10_at_once_so_a_full_run_leaves_runners_for_other_prs(self):
        self.assertIn("max-parallel: 10", self.shard_job())

    def test_a_step_warns_at_80_percent_of_its_budget(self):
        self.assertIn("warn_seconds=$((max_seconds * 8 / 10))", ACTION)
        self.assertIn('if [ "$SECONDS" -ge "$warn_seconds" ] && [ -z "$warned" ]; then', ACTION)
        self.assertIn("echo \"::warning::Client GameTests passed 80% of the", ACTION)

    def test_the_evidence_run_has_the_same_limit_and_no_shard(self):
        # record-evidence.yml runs one scenario with no client-shard; its jobs stop at 5 minutes like the rest.
        evidence = (REPO / ".github/workflows/record-evidence.yml").read_text()
        self.assertNotIn("client-shard:", evidence)
        self.assertIn("name: compiled-evidence", evidence)


if __name__ == "__main__":
    unittest.main()
