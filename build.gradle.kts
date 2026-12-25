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

    // 在配置阶段捕获纯数据快照，避免任务动作引用 Project/subprojects 导致 configuration cache 失效。
    val rootDirectory = rootDir
    val pureJvmCoreSet = pureJvmCores.toSet()
    val dataOrModelCoreSet = dataOrModelCores.toSet()
    val featureForbiddenCoreSet = featureForbiddenCores.toSet()
    val forbiddenImports = forbiddenAndroidImports.toList()
    val modulePaths = subprojects.map { it.path }
    val androidModulePaths = subprojects
        .filter { it.plugins.hasPlugin("com.android.library") || it.plugins.hasPlugin("com.android.application") }
        .map { it.path }
        .toSet()
    val projectDependenciesByModule = subprojects.associate { module ->
        val dependencies = mutableSetOf<String>()
        module.configurations
            .filterNot { it.name.contains("test", ignoreCase = true) }
            .forEach { configuration ->
                configuration.dependencies.forEach { dependency ->
                    if (dependency is ProjectDependency) dependencies += dependency.path
                }
            }
        module.path to dependencies.toSet()
    }
    val externalDependenciesByModule = subprojects.associate { module ->
        val dependencies = mutableSetOf<String>()
        module.configurations
            .filterNot { it.name.contains("test", ignoreCase = true) }
            .forEach { configuration ->
                configuration.dependencies.forEach { dependency ->
                    if (dependency is ExternalModuleDependency) {
                        dependencies += "${dependency.group}:${dependency.name}"
                    }
                }
            }
        module.path to dependencies.toSet()
    }
    val sourceDirectoriesByModule = subprojects.associate { module ->
        module.path to module.file("src/main")
    }
    inputs.files(sourceDirectoriesByModule.values)

    doLast {
        val violations = mutableListOf<String>()
        val featurePaths = modulePaths.filter { it.startsWith(":feature:") }.toSet()

        modulePaths.forEach { modulePath ->
            val projectDependencies = projectDependenciesByModule[modulePath].orEmpty()
            val externalDependencies = externalDependenciesByModule[modulePath].orEmpty()

            if (modulePath in pureJvmCoreSet) {
                if (modulePath in androidModulePaths) {
                    violations += "$modulePath: pure JVM core module must not apply an Android plugin"
                }
                sourceDirectoriesByModule[modulePath]?.walkTopDown()
                    ?.filter { it.isFile && it.extension in setOf("kt", "java") }
                    ?.forEach { source ->
                        source.readLines().forEach { line ->
                            val trimmed = line.trim()
                            if (trimmed.startsWith("import ")) {
                                forbiddenImports
                                    .firstOrNull { trimmed.startsWith("import $it") }
                                    ?.let {
                                        violations += "$modulePath: ${source.relativeTo(rootDirectory)} imports forbidden Android API ($trimmed)"
                                    }
                            }
                        }
                    }
            }

            if (modulePath == ":core:designsystem") {
                (projectDependencies intersect dataOrModelCoreSet).forEach {
                    violations += ":core:designsystem must not depend on $it"
                }
            }

            if (modulePath in featurePaths) {
                (projectDependencies intersect featureForbiddenCoreSet).forEach {
                    violations += "$modulePath must not depend on $it"
                }
                (projectDependencies intersect (featurePaths - modulePath)).forEach {
                    violations += "$modulePath must not depend on another feature ($it)"
                }
            }

            if (modulePath == ":core:player" && ":core:data" in projectDependencies) {
                violations += ":core:player must not depend on :core:data"
            }

            if (modulePath != ":feature:login" &&
                externalDependencies.any { it.startsWith("androidx.webkit:") }
            ) {
                violations += "$modulePath must not depend on androidx.webkit (AUTH-09 fallback only, :feature:login only)"
            }
        }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Architecture check failed:\n" + violations.joinToString("\n") { " - $it" },
            )
        }
        logger.lifecycle("Architecture check passed (${modulePaths.size} modules).")
    }
}

// 所有模块的 check 都触发根 architectureCheck，保证普通 ./gradlew check 执行依赖规则。
subprojects {
    tasks.matching { it.name == "check" }.configureEach {
        dependsOn(":architectureCheck")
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
