// Applied by build.gradle.kts; tools/tests/mirror_allow_list_gate_check.py applies it to a scratch project to test the swap.
// Stands in for FAIL_ON_PROJECT_REPOS (see settings.gradle.kts): only Loom's repositories and GeckoLib's may exist. Where
// gradle/ci-central-mirror.init.gradle.kts is applied, it gives Central's repository the URL of Google's mirror of it (ADR 0101),
// so there Central itself is refused and only the mirror is allowed: a rewrite that stops matching fails here, not silently.
// The script counts as applied on GitHub Actions, where tools/ci-gradle-resolve.sh installs it (so CI without it fails here
// too), and on any machine that has it among its init scripts, such as a cloud container's warmed Gradle home (#1632).
// Elsewhere the mirror is refused.
val centralFromMirror = providers.environmentVariable("GITHUB_ACTIONS").orNull == "true" ||
	gradle.startParameter.allInitScripts.any { it.name == "ci-central-mirror.init.gradle.kts" }
val allowedRepositoryUrls = setOf(
	"https://maven.fabricmc.net/",
	"https://libraries.minecraft.net/",
	if (centralFromMirror) "https://maven-central.storage-download.googleapis.com/maven2/" else "https://repo.maven.apache.org/maven2/",
	"https://dl.cloudsmith.io/public/geckolib3/geckolib/maven/",
)
gradle.projectsEvaluated {
	val unexpected = repositories.filter { repo ->
		!repo.name.startsWith("LoomLocal") && !repo.name.startsWith("LoomGlobal") &&
			(repo as? MavenArtifactRepository)?.url?.toString() !in allowedRepositoryUrls
	}
	check(unexpected.isEmpty()) {
		"Project repositories outside Loom's own and GeckoLib's: ${unexpected.map { it.name }}. " +
			"Declare dependencies from Fabric's, Mojang's or Maven Central only, or audit the new repository and list it here. " +
			"Where ci-central-mirror.init.gradle.kts applies (GitHub Actions, or that script in the Gradle home's init.d), Central must be the mirror ADR 0101 names."
	}
}
