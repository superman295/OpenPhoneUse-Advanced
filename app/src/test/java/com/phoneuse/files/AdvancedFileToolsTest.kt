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
    @Test fun readPaginationUsesLinesNotCharacters() {
        val (root, tools) = fixture()
        val path = File(root, "lines.txt")
        path.writeText((1..20).joinToString("\n") { "line-$it" })
        val first = tools.readText(path.absolutePath, offset = 0, maxChars = 5)
        val second = tools.readText(path.absolutePath, offset = 5, maxChars = 5)
        val last = tools.readText(path.absolutePath, offset = 19, maxChars = 5)
        assertTrue(first.contains("1: line-1"))
        assertTrue(first.contains("5: line-5"))
        assertTrue(first.contains("next offset=5"))
        assertTrue(second.contains("6: line-6"))
        assertTrue(second.contains("10: line-10"))
        assertTrue(last.contains("20: line-20"))
    }

    @Test fun rejectedMultiFilePatchDoesNotWriteEarlierFiles() {
        val (root, tools) = fixture()
        val one = File(root, "one.txt")
        val two = File(root, "two.txt")
        one.writeText("old-one\n")
        two.writeText("old-two\n")
        val patch = """
            --- a/one.txt
            +++ b/one.txt
            @@ -1,1 +1,1 @@
            -old-one
            +new-one
            --- a/two.txt
            +++ b/two.txt
            @@ -1,1 +1,1 @@
            -missing
            +new-two
        """.trimIndent()
        org.junit.Assert.assertThrows(FileToolException::class.java) { tools.applyPatch(patch) }
        assertEquals("old-one\n", one.readText())
        assertEquals("old-two\n", two.readText())
    }

    @Test fun generatedDiffHasApplicableHunkHeader() {
        val (root, tools) = fixture()
        val left = File(root, "left.txt")
        val right = File(root, "right.txt")
        left.writeText("one\ntwo\nthree\n")
        right.writeText("one\nTWO\nthree\n")
        val diff = tools.diffFiles(left.absolutePath, right.absolutePath)
        assertTrue(diff.contains(Regex("""@@ -\d+,\d+ \+\d+,\d+ @@""")))
        assertTrue(diff.contains("-two"))
        assertTrue(diff.contains("+TWO"))
    }

    @Test fun xmlValidationAcceptsWellFormedXmlWithoutDoctype() {
        val (root, tools) = fixture()
        val xml = File(root, "valid.xml")
        xml.writeText("<root><child attr=\"x\">ok</child></root>")
        assertTrue(tools.validate(xml.absolutePath).startsWith("valid XML"))
    }

    @Test fun restorePreservesGitMetadataAndRestoresHiddenFiles() {
        val (root, tools) = fixture()
        val project = File(root, "project")
        project.mkdirs()
        File(project, ".git").mkdirs()
        File(project, ".gitignore").writeText("build/\n")
        File(project, "visible.txt").writeText("before\n")
        tools.backup(listOf(project.absolutePath))
        File(project, ".gitignore").writeText("changed\n")
        File(project, "visible.txt").writeText("changed\n")
        File(project, ".git/HEAD").writeText("ref: refs/heads/work\n")
        val backupRoot = File(root, ".OpenPhoneUseBackups")
        val stamp = backupRoot.listFiles()!!.minByOrNull { it.name }!!
        val backupProject = File(stamp, "project")
        assertTrue(File(backupProject, ".gitignore").exists())
        tools.restore(backupProject.absolutePath, project.absolutePath)
        assertEquals("build/\n", File(project, ".gitignore").readText())
        assertEquals("before\n", File(project, "visible.txt").readText())
        assertEquals("ref: refs/heads/work\n", File(project, ".git/HEAD").readText())
    }

    @Test fun exactEditRejectsOversizedFileInsteadOfTruncatingIt() {
        val (root, tools) = fixture()
        val path = File(root, "large.txt")
        java.io.RandomAccessFile(path, "rw").use { it.setLength(8_000_009) }
        val error = org.junit.Assert.assertThrows(FileToolException::class.java) {
            tools.replaceText(path.absolutePath, listOf("x" to "y"))
        }
        assertTrue(error.message.orEmpty().contains("too large"))
    }

}
