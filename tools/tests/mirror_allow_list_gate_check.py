"""Tests the project repository allow-list in gradle/repository-allow-list.gradle.kts (ADR 0101, ADR 0152): Central must be Google's mirror where
gradle/ci-central-mirror.init.gradle.kts applies (GITHUB_ACTIONS=true, or that script among Gradle's init scripts), and Central itself elsewhere.

It applies the allow-list to a scratch project and runs `help` offline through the repo's wrapper, once per case, so it needs the repo's Gradle
wrapper. It does not use the Gradle batch of the other checks, so CASES is empty. Its name misses the test_*.py glob of the tool-tests job; the
build-checks CI job and the pre-push hook run it.
Usage: tools/py tools/tests/gate_checks.py mirror_allow_list
"""
import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

CASES: dict = {}

ROOT = Path(__file__).resolve().parents[2]
ALLOW_LIST = ROOT / "gradle" / "repository-allow-list.gradle.kts"
INIT_SCRIPT = ROOT / "gradle" / "ci-central-mirror.init.gradle.kts"
MIRROR = "https://maven-central.storage-download.googleapis.com/maven2/"
REFUSED = "Project repositories outside Loom's own and GeckoLib's"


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
        shutil.rmtree(cls.scratch, ignore_errors=True)

    @classmethod
    def env(cls) -> dict[str, str]:
        env = {key: value for key, value in os.environ.items() if key != "GITHUB_ACTIONS"}
        env["GRADLE_USER_HOME"] = str(cls.home)
        env["GRADLE_OPTS"] = f"-Dorg.gradle.daemon.registry.base={cls.scratch / 'daemon-registry'}"
        return env

    def run_help(self, repository: str, github_actions: bool, init_script: bool) -> subprocess.CompletedProcess[str]:
        (self.scratch / "build.gradle.kts").write_text(f"repositories {{\n\t{repository}\n}}\napply(from = {str(ALLOW_LIST)!r})\n".replace("'", '"'))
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


if __name__ == "__main__":
    unittest.main()
