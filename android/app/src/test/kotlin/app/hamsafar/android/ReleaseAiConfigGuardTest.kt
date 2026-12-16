package app.hamsafar.android

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the release boundary of the temporary direct-Arvan bridge:
 *  - `release` must hardcode DIRECT_AI off with empty key material.
 *  - Release packaging tasks must depend on the local-config guard.
 * Reading the module build script keeps this check honest without needing
 * a release build to run.
 */
class ReleaseAiConfigGuardTest {

    @Test
    fun `release build hardcodes direct ai off and empty key`() {
        val release = extractBlock(buildScript(), "release {")
        assertTrue(release.contains("\"DIRECT_AI_ENABLED\", \"false\""))
        assertTrue(
            Regex("""DIRECT_AI_API_KEY"\s*,\s*quotedBuildConfigString\(""\)""")
                .containsMatchIn(release),
        )
        assertFalse(release.contains("directAiApiKey"))
        assertFalse(release.contains("directAiDebugEnabled"))
    }

    @Test
    fun `release packaging is guarded against local direct ai config`() {
        val script = buildScript()
        assertTrue(script.contains("verifyNoDirectAiSecretsInRelease"))
        assertTrue(script.contains("assembleRelease"))
        assertTrue(script.contains("bundleRelease"))
    }

    private fun buildScript(): String {
        val candidates = listOf(
            File("build.gradle.kts"),
            File("android/app/build.gradle.kts"),
            File("../app/build.gradle.kts"),
        )
        candidates.firstOrNull { it.isFile }?.let { return it.readText() }
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val candidate = File(dir, "android/app/build.gradle.kts")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("Could not locate app/build.gradle.kts")
    }

    private fun extractBlock(source: String, marker: String): String {
        val start = source.indexOf(marker)
        require(start >= 0) { "marker not found: $marker" }
        val braceStart = source.indexOf('{', start)
        var depth = 0
        for (i in braceStart until source.length) {
            when (source[i]) {
                '{' -> depth += 1
                '}' -> {
                    depth -= 1
                    if (depth == 0) return source.substring(braceStart + 1, i)
                }
            }
        }
        error("unbalanced block for $marker")
    }
}
