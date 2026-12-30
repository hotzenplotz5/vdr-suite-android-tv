plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

/**
 * Contract-First CI Guard (Phase A0):
 * Fails the build if any source file references browser-private API routes (`/api/v1/browser/`),
 * unversioned legacy VDR endpoints, or disables Android backup restrictions in the app manifest.
 */
tasks.register("verifyContractGuards") {
    group = "verification"
    description = "Checks Public-v1 contract invariants across all Kotlin/XML sources."
    doLast {
        val forbiddenPatterns = listOf(
            "/api/v1/browser/",
            "browserSession",
            "vdr_suite_session",
            "X-CSRF-Token",
        )
        val sourceRoots = listOf("app", "core", "feature")
            .map { file(it) }
            .filter { it.exists() }

        val violations = mutableListOf<String>()
        sourceRoots.forEach { root ->
            root.walkTopDown()
                .filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }
                .filter { !it.path.contains("/build/") && !it.path.contains("/test/") }
                .forEach { sourceFile ->
                    val content = sourceFile.readText()
                    forbiddenPatterns.forEach { pattern ->
                        if (content.contains(pattern)) {
                            violations += "${sourceFile.relativeTo(projectDir)}: forbidden reference '$pattern'"
                        }
                    }
                }
        }

        val appManifest = file("app/src/main/AndroidManifest.xml")
        if (appManifest.exists()) {
            val manifestText = appManifest.readText()
            if (!manifestText.contains("""android:allowBackup="false"""")) {
                violations += "app/src/main/AndroidManifest.xml: must declare android:allowBackup=\"false\""
            }
        }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "VDR-Suite Contract Guard failed:\n" + violations.joinToString("\n") { "  - $it" }
            )
        }
        logger.lifecycle("VDR-Suite Contract Guard PASSED.")
    }
}
