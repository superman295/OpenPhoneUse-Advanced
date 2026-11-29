package com.phoneuse.files

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedFileToolsTest {
    private fun fixture(): Pair<File, AdvancedFileTools> {
        val root = Files.createTempDirectory("opu-files-test").toFile()
        return root to AdvancedFileTools(root, storagePrefix = root.absolutePath)
    }

    @Test fun writeReadReplaceAndBackup() {
        val (root, tools) = fixture()
        val path = File(root, "src/main.txt").absolutePath
        assertTrue(tools.writeText(path, "one\ntwo\n").startsWith("created"))
        assertTrue(tools.readText(path).contains("1: one"))
        assertTrue(tools.replaceText(path, listOf("two" to "three")).contains("backup saved"))
        assertEquals("one\nthree\n", File(root, "src/main.txt").readText())
        assertTrue(File(root, ".OpenPhoneUseBackups").exists())
    }

    @Test fun unifiedPatchUpdatesSourceFile() {
        val (root, tools) = fixture()
        val path = File(root, "app.py")
        path.writeText("def run():\n    return 1\n")
        val patch = """
            --- a/app.py
            +++ b/app.py
            @@ -1,2 +1,2 @@
             def run():
            -    return 1
            +    return 2
        """.trimIndent()
        assertTrue(tools.applyPatch(patch).contains("updated app.py"))
        assertEquals("def run():\n    return 2", path.readText())
    }

    @Test fun zipSlipCannotEscapeTargetDirectory() {
        val (root, tools) = fixture()
        val zipFile = File(root, "evil.zip")
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("../escape.txt"))
            zip.write("bad".toByteArray())
            zip.closeEntry()
        }
        val target = File(root, "out")
        val error = org.junit.Assert.assertThrows(FileToolException::class.java) {
            tools.unzipArchive(zipFile.absolutePath, target.absolutePath)
        }
        assertTrue(error.message.orEmpty().contains("escapes"))
        assertFalse(File(root, "escape.txt").exists())
    }

    @Test fun analysisAndValidationReportRealFiles() {
        val (root, tools) = fixture()
        File(root, "package.json").writeText("{\"scripts\":{\"test\":\"node test.js\"}}")
        File(root, "src").mkdirs()
        File(root, "src/test.js").writeText("function x() { return 1; }\n")
        val analysis = tools.analyzeProject(root.absolutePath)
        assertTrue(analysis.contains("JavaScript"))
        assertTrue(analysis.contains("package.json"))
        assertTrue(tools.validate(File(root, "package.json").absolutePath).startsWith("valid JSON"))
        assertTrue(tools.validate(File(root, "src/test.js").absolutePath).contains("valid"))
    }
}
