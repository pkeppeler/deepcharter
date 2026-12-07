"""Tests the project repository allow-list in gradle/repository-allow-list.gradle.kts (ADR 0101, ADR 0152): Central must be Google's mirror where
gradle/ci-central-mirror.init.gradle.kts applies (GITHUB_ACTIONS=true, or that script among Gradle's init scripts), and Central itself elsewhere.

It applies the allow-list to a scratch project and runs `help` offline through the repo's wrapper, once per case, so it needs the repo's Gradle
wrapper. It does not use the Gradle batch of the other checks, so CASES is empty. Its name misses the test_*.py glob of the tool-tests job; the
build-checks CI job and the pre-push hook run it.
Usage: tools/py tools/tests/gate_checks.py mirror_allow_list
"""
import os
import shutil
import signal
import subprocess
import tempfile
import time
import unittest
from pathlib import Path

CASES: dict = {}

ROOT = Path(__file__).resolve().parents[2]
ALLOW_LIST = ROOT / "gradle" / "repository-allow-list.gradle.kts"
INIT_SCRIPT = ROOT / "gradle" / "ci-central-mirror.init.gradle.kts"
MIRROR = "https://maven-central.storage-download.googleapis.com/maven2/"
REFUSED = "Project repositories outside Loom's own and GeckoLib's"
# How long teardown waits for the private daemons to exit after --stop. A daemon still writes into its Gradle home (gc.properties) after
# --stop returns, so removing the scratch directory before it exits leaves part of it behind (#1934).
DAEMON_EXIT_SECONDS = 30.0


def alive(pid: int) -> bool:
    try:
        os.kill(pid, 0)
    except ProcessLookupError:
        return False
    except PermissionError:  # alive, owned by another user
        pass
    return True


def wait_for_exit(pids: set[int], deadline_seconds: float) -> set[int]:
    """Polls until every pid has exited or the deadline passes; returns the pids still alive."""
    deadline = time.monotonic() + deadline_seconds
    while True:
        living = {pid for pid in pids if alive(pid)}
        if not living or time.monotonic() >= deadline:
            return living
        time.sleep(0.1)


class MirrorAllowListTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.scratch = Path(tempfile.mkdtemp(prefix="mirror-allow-list-"))
        # The init script requires a plugin repository on Central (which it rewrites to the mirror). The daemon JVM criteria are the repo's;
        # warnings fail the run as in the real build, so a deprecated API in the allow-list fails here too.
        (cls.scratch / "settings.gradle.kts").write_text('pluginManagement {\n\trepositories {\n\t\tmavenCentral()\n\t}\n}\nrootProject.name = "fixture"\n')
        (cls.scratch / "gradle").mkdir()
        (cls.scratch / "gradle.properties").write_text("org.gradle.jvmargs=-Xmx256m\norg.gradle.warning.mode=fail\norg.gradle.configuration-cache=true\n")
        shutil.copy(ROOT / "gradle" / "gradle-daemon-jvm.properties", cls.scratch / "gradle" / "gradle-daemon-jvm.properties")
        # A Gradle home of its own, so an init script installed in the machine's init.d (a cloud container has one) never applies. It
        # links the machine's wrapper dists and provisioned JDKs, so nothing is downloaded: the runs are offline.
        cls.home = cls.scratch / "gradle-home"
        cls.home.mkdir()
        user_home = Path(os.environ.get("GRADLE_USER_HOME") or Path.home() / ".gradle")
        for linked in ("wrapper", "jdks"):
            if (user_home / linked).is_dir():
                (cls.home / linked).symlink_to(user_home / linked)

    @classmethod
    def tearDownClass(cls):
        # The daemon has its own registry (env below), so --stop ends only the daemon these runs started, never another checkout's.
        subprocess.run([str(ROOT / "gradlew"), "-p", str(cls.scratch), "--stop"], cwd=ROOT, env=cls.env(), capture_output=True, check=False)
        # Each daemon names its log after its pid in that registry; --stop returns before the daemon exits, so wait for the pids.
        pids = {int(log.stem.removeprefix("daemon-").removesuffix(".out")) for log in (cls.scratch / "daemon-registry").glob("*/daemon-*.out.log")}
        living = wait_for_exit(pids, DAEMON_EXIT_SECONDS)
        if living:
            raise RuntimeError(f"Gradle daemon(s) {sorted(living)} still running {DAEMON_EXIT_SECONDS:.0f} s after --stop; {cls.scratch} left in place")
        shutil.rmtree(cls.scratch)

    @classmethod
    def env(cls) -> dict[str, str]:
        env = {key: value for key, value in os.environ.items() if key != "GITHUB_ACTIONS"}
        env["GRADLE_USER_HOME"] = str(cls.home)
        env["GRADLE_OPTS"] = f"-Dorg.gradle.daemon.registry.base={cls.scratch / 'daemon-registry'}"
        return env

    def run_help(self, repository: str, github_actions: bool, init_script: bool) -> subprocess.CompletedProcess[str]:
        (self.scratch / "build.gradle.kts").write_text(f'repositories {{\n\t{repository}\n}}\napply(from = "{ALLOW_LIST}")\n')
        env = self.env()
        if github_actions:
            env["GITHUB_ACTIONS"] = "true"
        command = [str(ROOT / "gradlew"), "-p", str(self.scratch), "--offline", "-q", "--console=plain", "help"]
        if init_script:
            command[1:1] = ["--init-script", str(INIT_SCRIPT)]
        return subprocess.run(command, cwd=ROOT, env=env, capture_output=True, text=True, check=False)

    def assert_refused(self, done: subprocess.CompletedProcess[str]) -> None:
        self.assertNotEqual(done.returncode, 0, done.stdout + done.stderr)
        self.assertIn(REFUSED, done.stderr)

    def test_github_actions_without_the_init_script_refuses_central(self):
        self.assert_refused(self.run_help("mavenCentral()", github_actions=True, init_script=False))

    def test_the_init_script_off_github_actions_accepts_the_mirror(self):
        done = self.run_help("mavenCentral()", github_actions=False, init_script=True)
        self.assertEqual(done.returncode, 0, done.stdout + done.stderr)

    def test_neither_refuses_the_mirror(self):
        self.assert_refused(self.run_help(f'maven("{MIRROR}")', github_actions=False, init_script=False))

    def test_teardown_waits_for_a_pid_to_exit_and_reports_one_past_the_deadline(self):
        # Detached like a Gradle daemon (a child of ours would stay a zombie, still alive to kill(pid, 0), until we reaped it).
        def detached(seconds: str) -> int:
            return int(subprocess.run(["sh", "-c", f"sleep {seconds} >/dev/null 2>&1 & echo $!"], capture_output=True, text=True, check=True).stdout)

        brief, lingering = detached("0.5"), detached("30")
        try:
            self.assertEqual(set(), wait_for_exit({brief}, 10.0))
            self.assertEqual({lingering}, wait_for_exit({lingering}, 0.3))
        finally:
            os.kill(lingering, signal.SIGTERM)

if __name__ == "__main__":
    unittest.main()
