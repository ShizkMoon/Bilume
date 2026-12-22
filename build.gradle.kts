import org.gradle.api.artifacts.ExternalModuleDependency
import org.gradle.api.artifacts.ProjectDependency

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
}

// Dependency rules from docs/technical-design.md §4.1, enforced on every `check` via the root task.
private val pureJvmCores = setOf(
    ":core:model",
    ":core:common",
    ":core:network",
    ":core:player",
    ":core:danmaku",
)

private val dataOrModelCores = setOf(
    ":core:model",
    ":core:common",
    ":core:network",
    ":core:auth",
    ":core:datastore",
    ":core:database",
    ":core:data",
    ":core:player",
    ":core:danmaku",
)

private val featureForbiddenCores = setOf(":core:network", ":core:database", ":core:datastore")

private val forbiddenAndroidImports = listOf("android.", "androidx.compose.", "androidx.media3.")

tasks.register("architectureCheck") {
    group = "verification"
    description = "Checks the module dependency rules from docs/technical-design.md §4.1."

    doLast {
        val violations = mutableListOf<String>()
        val featurePaths = subprojects
            .map { it.path }
            .filter { it.startsWith(":feature:") }
            .toSet()

        subprojects.forEach { module ->
            val projectDependencies = mutableSetOf<String>()
            val externalDependencies = mutableSetOf<String>()
            module.configurations
                .filterNot { it.name.contains("test", ignoreCase = true) }
                .forEach { configuration ->
                    configuration.dependencies.forEach { dependency ->
                        when (dependency) {
                            is ProjectDependency -> projectDependencies += dependency.path
                            is ExternalModuleDependency ->
                                externalDependencies += "${dependency.group}:${dependency.name}"
                        }
                    }
                }

            if (module.path in pureJvmCores) {
                if (module.plugins.hasPlugin("com.android.library") ||
                    module.plugins.hasPlugin("com.android.application")
                ) {
                    violations += "${module.path}: pure JVM core module must not apply an Android plugin"
                }
                module.file("src/main").walkTopDown()
                    .filter { it.isFile && it.extension in setOf("kt", "java") }
                    .forEach { source ->
                        source.readLines().forEach { line ->
                            val trimmed = line.trim()
                            if (trimmed.startsWith("import ")) {
                                forbiddenAndroidImports
                                    .firstOrNull { trimmed.startsWith("import $it") }
                                    ?.let {
                                        violations += "${module.path}: ${source.relativeTo(rootDir)} imports forbidden Android API ($trimmed)"
                                    }
                            }
                        }
                    }
            }

            if (module.path == ":core:designsystem") {
                (projectDependencies intersect dataOrModelCores).forEach {
                    violations += ":core:designsystem must not depend on $it"
                }
            }

            if (module.path in featurePaths) {
                (projectDependencies intersect featureForbiddenCores).forEach {
                    violations += "${module.path} must not depend on $it"
                }
                (projectDependencies intersect (featurePaths - module.path)).forEach {
                    violations += "${module.path} must not depend on another feature ($it)"
                }
            }

            if (module.path == ":core:player" && ":core:data" in projectDependencies) {
                violations += ":core:player must not depend on :core:data"
            }

            if (module.path != ":feature:login" &&
                externalDependencies.any { it.startsWith("androidx.webkit:") }
            ) {
                violations += "${module.path} must not depend on androidx.webkit (AUTH-09 fallback only, :feature:login only)"
            }
        }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Architecture check failed:\n" + violations.joinToString("\n") { " - $it" },
            )
        }
        logger.lifecycle("Architecture check passed (${subprojects.size} modules).")
    }
}

tasks.register("checkReleaseApkSize") {
    group = "verification"
    description = "Fails when the release APK exceeds the 15 MB PERF-07 budget."
    dependsOn(":app:assembleRelease")

    val apkDirectory = layout.projectDirectory.dir("app/build/outputs/apk/release")
    val limitBytes = 15L * 1024 * 1024
    doLast {
        val apk = apkDirectory.asFile
            .listFiles { file -> file.isFile && file.name.endsWith(".apk") }
            ?.maxByOrNull { it.length() }
            ?: throw GradleException("No release APK found in ${apkDirectory.asFile}")
        val sizeMb = apk.length() / (1024.0 * 1024.0)
        val formatted = String.format("%.2f MB", sizeMb)
        if (apk.length() > limitBytes) {
            throw GradleException("Release APK ${apk.name} is $formatted, above the 15 MB budget")
        }
        logger.lifecycle("Release APK ${apk.name} is $formatted (budget 15 MB)")
    }
}
