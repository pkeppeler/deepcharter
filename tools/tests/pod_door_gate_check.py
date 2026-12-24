"""Tests the pod door gate (tools/PodDoorGate.java, gradle/pod-door-gate.gradle.kts): a pod made or removed outside `Pods` fails.

Each tree is compiled with javac against small stand-ins and scanned by the gate, so it needs JDK 25 on PATH. It does not use the Gradle
batch of the other checks, so CASES is empty.
Usage: tools/py tools/tests/gate_checks.py pod_door
"""
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
CASES = {}
POD = "io/github/pkeppeler/deepcharter/pod/"
STANDINS = {
    "net/minecraft/world/entity/Entity.java": """package net.minecraft.world.entity;
public class Entity { public void discard() {} public void add(Entity e) {} }
""",
    "net/minecraft/world/entity/EntityType.java": """package net.minecraft.world.entity;
public class EntityType<T extends Entity> { public T create(Object level) { return null; } }
""",
    POD + "PodEntity.java": """package io.github.pkeppeler.deepcharter.pod;
public class PodEntity extends net.minecraft.world.entity.Entity {}
""",
    POD + "PodRegistry.java": """package io.github.pkeppeler.deepcharter.pod;
import net.minecraft.world.entity.EntityType;
public class PodRegistry {
    public static final EntityType<PodEntity> POD = new EntityType<>();
    public static final java.util.function.Supplier<PodEntity> FACTORY = PodEntity::new;
    public static EntityType<PodEntity> typeOf(int chassis) { return POD; }
}
""",
    POD + "Pods.java": """package io.github.pkeppeler.deepcharter.pod;
public class Pods {
    public static PodEntity spawn() { return PodRegistry.POD.create(null); }
    public static void remove(PodEntity pod) { pod.discard(); }
}
""",
}
HEADER = """package fx;
import io.github.pkeppeler.deepcharter.pod.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
public class Feature {
"""


def scan(body: str) -> subprocess.CompletedProcess:
    with tempfile.TemporaryDirectory() as work:
        source, classes = Path(work, "src"), Path(work, "classes")
        files = {**STANDINS, "fx/Feature.java": HEADER + body + "\n}\n"}
        for name, text in files.items():
            path = source / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text)
        subprocess.run(["javac", "-d", str(classes), *(str(source / name) for name in files)], check=True, capture_output=True)
        return subprocess.run(["java", str(REPO / "tools/PodDoorGate.java"), "--classes", str(classes), "--sources", str(source)],
                              capture_output=True, text=True, check=False)


class PodDoorGate(unittest.TestCase):
    def fails(self, body: str, what: str) -> None:
        done = scan(body)
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn(what, done.stdout)
        self.assertIn("Pods.spawn or Pods.remove", done.stdout)

    def passes(self, body: str) -> None:
        done = scan(body)
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)

    def test_the_door_and_the_registrys_factory_pass(self):
        self.passes("void f(PodEntity pod) { Pods.remove(pod); Pods.spawn(); }")

    def test_a_bare_create_fails(self):
        self.fails("Object f() { return PodRegistry.POD.create(null); }", "makes a pod (EntityType.create)")

    def test_a_create_handed_straight_on_as_an_entity_fails(self):
        self.fails("void f(Entity e) { e.add(PodRegistry.POD.create(null)); }", "makes a pod")

    def test_a_create_of_a_type_asked_for_fails_without_a_cast(self):
        self.fails("void f(java.util.List<Object> list) { list.add(PodRegistry.typeOf(0).create(null)); }", "makes a pod")

    def test_a_create_of_a_type_passed_in_fails_at_its_cast(self):
        self.fails("void f(EntityType<PodEntity> type) { PodEntity pod = type.create(null); }", "makes a pod")

    def test_a_bare_discard_and_a_reference_fail(self):
        self.fails("void f(PodEntity pod) { pod.discard(); }", "removes a pod (discard)")
        self.fails("Runnable f(PodEntity pod) { return pod::discard; }", "removes a pod (discard)")

    def test_another_entity_passes(self):
        self.passes("void f(Entity e, EntityType<Entity> type) { e.discard(); Object made = type.create(null); }")

    def test_a_marker_with_a_reason_passes_and_one_without_fails(self):
        self.passes("void f(PodEntity pod) {\n    // pod-door: a stand-in never added to the world\n    pod.discard();\n}")
        self.fails("void f(PodEntity pod) {\n    pod.discard(); // pod-door:\n}", "removes a pod")


if __name__ == "__main__":
    unittest.main()
