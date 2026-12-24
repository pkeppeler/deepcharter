// Pod door gate (#2350): the mod makes and removes a pod only through pod/Pods, which takes a PodReason and writes the play log. This
// fails the build on one anywhere else. The scan is tools/PodDoorGate.java, over the compiled classes; what it sees, what it does not, and
// the marker `// pod-door: <reason>` are in its header. tools/tests/pod_door_gate_check.py runs it over fixture trees.
tasks.register("checkPodDoorGate") {
	group = "verification"
	description = "Fails on a pod made or removed outside pod/Pods."
	val sourceSets = project.the<SourceSetContainer>()
	val mainClasses = sourceSets["main"].output.classesDirs
	val clientClasses = sourceSets["client"].output.classesDirs
	val gateSource = file("tools/PodDoorGate.java")
	dependsOn("classes", "clientClasses")
	inputs.files(mainClasses, clientClasses).withPropertyName("classes")
	inputs.files(sourceSets["main"].java, sourceSets["client"].java).withPropertyName("modSources")
	inputs.file(gateSource).withPropertyName("gate")
	val sources = listOf(file("src/main/java"), file("src/client/java"))
	val root = projectDir
	doLast {
		val command = buildList {
			add(File(System.getProperty("java.home"), "bin/java").path)
			add(gateSource.path)
			add("--classes")
			addAll((mainClasses.files + clientClasses.files).map { it.path })
			add("--sources")
			addAll(sources.map { it.path })
		}
		val process = ProcessBuilder(command).directory(root).redirectErrorStream(true).start()
		val output = process.inputStream.bufferedReader().readText()
		if (process.waitFor() != 0) throw GradleException(output.trim())
	}
}

tasks.named("check") { dependsOn("checkPodDoorGate") }
