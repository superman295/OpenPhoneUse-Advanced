package com.phoneuse.files

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json

/**
 * Root-confined development file operations. These complement the original media-organizing [FileTools]: they are
 * for source trees and projects, keep writes inside shared storage, avoid symlink escapes, and make automatic backups
 * before overwriting or patching existing files.
 */
class AdvancedFileTools(
    root: File,
    private val storagePrefix: String = "/storage/emulated/0",
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val rootDir: File = root.canonicalFile
    private val backupRoot: File = File(rootDir, BACKUP_DIR)
    private val stampFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    fun readText(path: String, offset: Int = 0, maxChars: Int = DEFAULT_READ_CHARS, lineNumbers: Boolean = true): String {
        if (offset < 0) throw FileToolException("offset must not be negative")
        val f = existingFile(path)
        val maxLines = maxChars.coerceIn(1, MAX_LINES_PER_READ)
        val page = ArrayList<String>()
        var index = 0
        var hasMore = false
        f.bufferedReader(Charsets.UTF_8).use { reader ->
            while (true) {
                val line = reader.readLine() ?: break
                if (index >= offset) {
                    if (page.size < maxLines) {
                        page += line
                    } else {
                        hasMore = true
                        break
                    }
                }
                index++
            }
        }
        if (page.isEmpty()) return if (offset == 0 && index == 0) "(empty)" else "(no more lines)"
        val body = page.mapIndexed { i, line ->
            if (lineNumbers) "${offset + i + 1}: $line" else line
        }.joinToString("\n")
        val end = offset + page.size
        return body + if (hasMore) "\n… more lines, next offset=$end" else ""
    }

    fun readMany(paths: List<String>, maxCharsEach: Int = DEFAULT_READ_CHARS): String {
        if (paths.isEmpty()) throw FileToolException("paths is empty")
        if (paths.size > MAX_BATCH) throw FileToolException("at most $MAX_BATCH files per call")
        return paths.joinToString("\n\n") { path ->
            "### $path\n" + readText(path, maxChars = maxCharsEach, lineNumbers = true)
        }
    }

    fun writeText(path: String, content: String, append: Boolean = false, backup: Boolean = true): String {
        val f = resolve(path)
        if (isInBackup(f)) throw FileToolException("write into the backup folder is not allowed")
        if (f.exists() && f.isDirectory) throw FileToolException("is a directory: $path")
        val existed = f.exists()
        if (existed && backup) backupFiles(listOf(f))
        f.parentFile?.mkdirs()
        if (append) f.appendText(content, Charsets.UTF_8) else f.writeText(content, Charsets.UTF_8)
        return (if (append) "appended " else if (existed) "updated " else "created ") + display(f) +
            " (${content.length} chars)" + if (existed && backup) "; backup saved" else ""
    }

    fun replaceText(path: String, replacements: List<Pair<String, String>>, backup: Boolean = true): String {
        if (replacements.isEmpty()) throw FileToolException("replacements is empty")
        if (replacements.any { it.first.isEmpty() }) throw FileToolException("old text must not be empty")
        val f = existingFile(path)
        var text = readFullText(f)
        val changed = ArrayList<String>()
        for ((old, new) in replacements) {
            val count = text.split(old, ignoreCase = false).size - 1
            if (count == 0) throw FileToolException("old text not found: ${preview(old)}")
            text = text.replace(old, new)
            changed += "${preview(old)} ×$count"
        }
        if (backup) backupFiles(listOf(f))
        f.writeText(text, Charsets.UTF_8)
        return "updated ${display(f)}: " + changed.joinToString(", ") + if (backup) "; backup saved" else ""
    }

    fun searchContent(
        query: String,
        under: String = "",
        regex: Boolean = false,
        include: String = "*",
        contextLines: Int = 0,
        maxResults: Int = DEFAULT_SEARCH_RESULTS,
    ): String {
        if (query.isEmpty()) throw FileToolException("query is empty")
        val start = resolve(under)
        if (!start.isDirectory) throw FileToolException("not a directory: $under")
        val matcher: (String) -> Boolean = if (regex) {
            val re = try { Regex(query) } catch (e: Exception) { throw FileToolException("invalid regex: ${e.message}") }
            ({ line -> re.containsMatchIn(line) })
        } else {
            ({ line -> line.contains(query, ignoreCase = true) })
        }
        val glob = globMatcher(include)
        val hits = ArrayList<String>()
        var scanned = 0
        walkFiles(start) { f ->
            if (hits.size >= maxResults || scanned >= MAX_SEARCH_FILES) return@walkFiles
            if (!glob(f.name) || f.length() > MAX_SEARCH_FILE_BYTES) return@walkFiles
            scanned++
            val text = runCatching { decodeFile(f, MAX_SEARCH_FILE_CHARS) }.getOrNull() ?: return@walkFiles
            val lines = text.lines()
            lines.forEachIndexed { i, line ->
                if (hits.size < maxResults && matcher(line)) {
                    val from = (i - contextLines).coerceAtLeast(0)
                    val to = (i + contextLines).coerceAtMost(lines.lastIndex)
                    val excerpt = (from..to).joinToString("\n") { n -> "${n + 1}: ${lines[n]}" }
                    hits += "${display(f)}\n$excerpt"
                }
            }
        }
        if (hits.isEmpty()) return "no matches in $scanned files"
        return hits.joinToString("\n\n") + if (hits.size >= maxResults) "\n… result limit reached" else ""
    }

    fun diffFiles(left: String, right: String, context: Int = 3): String {
        val a = decodeFile(existingFile(left), MAX_FILE_CHARS).lines()
        val b = decodeFile(existingFile(right), MAX_FILE_CHARS).lines()
        return unifiedDiff(display(resolve(left)), display(resolve(right)), a, b, context)
    }

    fun zipPaths(paths: List<String>, target: String): String {
        if (paths.isEmpty()) throw FileToolException("paths is empty")
        val out = resolve(target)
        if (isInBackup(out)) throw FileToolException("cannot write archives into the backup folder")
        if (out.exists()) throw FileToolException("already exists: $target")
        out.parentFile?.mkdirs()
        val sources = paths.map { existing(it) }
        var count = 0
        ZipOutputStream(FileOutputStream(out)).use { zip ->
            for (src in sources) {
                if (isLink(src)) throw FileToolException("cannot zip a symlink: ${display(src)}")
                if (src.isFile) {
                    zipFile(zip, src, display(src))
                    count++
                } else {
                    walkFiles(src) { f ->
                        if (!isLink(f)) {
                            zipFile(zip, f, display(f))
                            count++
                        }
                    }
                }
            }
        }
        return "created ${display(out)} with $count files"
    }

    fun unzipArchive(archive: String, target: String): String {
        val src = existingFile(archive)
        val destDir = resolve(target)
        if (isInBackup(destDir)) throw FileToolException("cannot extract into the backup folder")
        if (!destDir.exists() && !destDir.mkdirs()) throw FileToolException("could not create: $target")
        if (!destDir.isDirectory) throw FileToolException("not a directory: $target")
        var count = 0
        ZipFile(src).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val out = File(destDir, entry.name).canonicalFile
                if (out != destDir && !out.path.startsWith(destDir.path + File.separator)) {
                    throw FileToolException("zip entry escapes the target directory: ${entry.name}")
                }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input -> Files.copy(input, out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
                    count++
                }
            }
        }
        return "extracted $count files to ${display(destDir)}"
    }

    fun backup(paths: List<String>): String {
        if (paths.isEmpty()) throw FileToolException("paths is empty")
        val files = paths.map { existing(it) }
        val dir = backupFiles(files)
        return "backup saved in ${display(dir)}"
    }

    fun restore(backupPath: String, target: String): String {
        val src = existing(backupPath)
        if (!isInBackup(src)) throw FileToolException("backupPath must be inside $BACKUP_DIR")
        val dest = resolve(target)
        if (isInBackup(dest)) throw FileToolException("cannot restore into the backup folder")
        if (dest.exists()) backupFiles(listOf(dest))
        deleteTree(dest, preserveTopLevel = setOf(".git"))
        copyTree(src, dest, copyAll = true)
        return "restored ${display(src)} -> ${display(dest)}"
    }

    fun analyzeProject(path: String): String {
        val dir = resolve(path)
        if (!dir.isDirectory) throw FileToolException("not a directory: $path")
        var files = 0
        var bytes = 0L
        val extensions = HashMap<String, Int>()
        val dependencyFiles = ArrayList<String>()
        val configFiles = ArrayList<String>()
        walkFiles(dir) { f ->
            files++
            bytes += f.length()
            val ext = f.name.substringAfterLast('.', "").lowercase().ifEmpty { "(none)" }
            extensions[ext] = (extensions[ext] ?: 0) + 1
            if (f.name in DEPENDENCY_FILES) dependencyFiles += display(f)
            if (f.name in CONFIG_FILES) configFiles += display(f)
        }
        val languages = extensions.entries
            .filter { it.key in LANGUAGE_EXTENSIONS }
            .sortedByDescending { it.value }
            .joinToString(", ") { "${LANGUAGE_EXTENSIONS[it.key]} (${it.value})" }
            .ifEmpty { "unknown" }
        val topExtensions = extensions.entries.sortedByDescending { it.value }.take(12)
            .joinToString(", ") { "${it.key} ${it.value}" }
        return buildString {
            append("project: ").append(display(dir).ifEmpty { "/" })
            append("\nfiles: ").append(files)
            append("\nbytes: ").append(bytes)
            append("\nlikely languages: ").append(languages)
            append("\nfile types: ").append(topExtensions)
            append("\ndependency files: ").append(if (dependencyFiles.isEmpty()) "none found" else dependencyFiles.joinToString(", "))
            append("\nconfig/build files: ").append(if (configFiles.isEmpty()) "none found" else configFiles.joinToString(", "))
        }
    }

    fun validate(path: String): String {
        val f = existingFile(path)
        val text = decodeFile(f, MAX_FILE_CHARS)
        return when (f.extension.lowercase()) {
            "json" -> try {
                Json.parseToJsonElement(text)
                "valid JSON: ${display(f)}"
            } catch (e: Exception) {
                "invalid JSON in ${display(f)}: ${e.message}"
            }
            "xml" -> {
                if (Regex("<!DOCTYPE", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                    "invalid XML in ${display(f)}: DOCTYPE is not accepted"
                } else try {
                    val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
                    factory.isExpandEntityReferences = false
                    runCatching { factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                    factory.newDocumentBuilder().parse(org.xml.sax.InputSource(java.io.StringReader(text)))
                    "valid XML: ${display(f)}"
                } catch (e: Exception) {
                    "invalid XML in ${display(f)}: ${e.message}"
                }
            }
            "kt", "kts", "java", "js", "ts", "c", "cpp", "h", "hpp" -> validateBrackets(text, display(f))
            "py" -> validatePythonShape(text, display(f))
            else -> "no local validator for .${f.extension}; use termux_run with the project's compiler/interpreter for authoritative validation"
        }
    }

    /** Applies a unified diff atomically for patch-match failures. Existing files are backed up before the first write. */
    fun applyPatch(patchText: String): String {
        val patches = parseUnifiedPatch(patchText)
        if (patches.isEmpty()) throw FileToolException("no file patches found")
        val affected = patches.mapNotNull { p ->
            val rel = p.newPath ?: p.oldPath ?: return@mapNotNull null
            resolve(rel).takeIf { it.exists() }
        }
        val pending = ArrayList<PendingPatch>()
        val done = ArrayList<String>()
        for (patch in patches) {
            val targetRel = patch.newPath ?: patch.oldPath ?: throw FileToolException("patch has no target path")
            val target = resolve(targetRel)
            if (isInBackup(target)) throw FileToolException("patch cannot write into the backup folder")
            if (patch.newPath == null) {
                if (!target.exists()) throw FileToolException("delete target not found: $targetRel")
                pending += PendingPatch(target, null)
                done += "deleted $targetRel"
                continue
            }
            val oldLines = if (target.exists()) readFullText(target).split('\n').dropTrailingEmpty() else emptyList()
            val newLines = applyHunks(oldLines, patch.hunks, targetRel)
            pending += PendingPatch(target, newLines)
            done += (if (patch.oldPath == null) "created " else "updated ") + targetRel
        }
        if (affected.isNotEmpty()) backupFiles(affected)
        for (item in pending) {
            if (item.newLines == null) {
                deleteTree(item.target)
            } else {
                item.target.parentFile?.mkdirs()
                item.target.writeText(item.newLines.joinToString("\n"), Charsets.UTF_8)
            }
        }
        return done.joinToString("\n") + if (affected.isNotEmpty()) "\nbackup saved" else ""
    }

    // --- internals ---

    private data class FilePatch(val oldPath: String?, val newPath: String?, val hunks: List<Hunk>)
    private data class Hunk(val oldStart: Int, val lines: List<Pair<Char, String>>)
    private data class PendingPatch(val target: File, val newLines: List<String>?)

    private fun parseUnifiedPatch(text: String): List<FilePatch> {
        val rows = text.split('\n').map { it.removeSuffix("\r") }
        val out = ArrayList<FilePatch>()
        var oldPath: String? = null
        var newPath: String? = null
        var hunks = ArrayList<Hunk>()
        var current = ArrayList<Pair<Char, String>>()
        var oldStart = 1
        var inFile = false
        var inHunk = false

        fun finishHunk() {
            if (inHunk) {
                hunks.add(Hunk(oldStart, current))
                current = ArrayList()
                inHunk = false
            }
        }
        fun finishFile() {
            if (inFile) {
                finishHunk()
                out += FilePatch(oldPath, newPath, hunks)
                hunks = ArrayList()
                inFile = false
            }
        }

        for (row in rows) {
            when {
                row.startsWith("--- ") -> {
                    finishFile()
                    oldPath = patchPath(row.substring(4))?.takeIf { it != "/dev/null" }
                    newPath = null
                    inFile = true
                }
                row.startsWith("+++ ") && inFile -> {
                    newPath = patchPath(row.substring(4))?.takeIf { it != "/dev/null" }
                }
                row.startsWith("@@") && inFile -> {
                    finishHunk()
                    val match = Regex("""@@\s+-(\d+)(?:,\d+)?\s+\+(\d+)(?:,\d+)?\s+@@""").find(row)
                        ?: throw FileToolException("unsupported patch hunk header: $row")
                    oldStart = match.groupValues[1].toInt()
                    inHunk = true
                }
                inHunk && (row.startsWith(" ") || row.startsWith("+") || row.startsWith("-")) -> {
                    current += row[0] to row.drop(1)
                }
                inHunk && row.startsWith("\\ No newline") -> Unit
                row.isEmpty() && inHunk -> current += ' ' to ""
            }
        }
        finishFile()
        return out
    }

    private fun patchPath(raw: String): String? {
        val first = raw.trim().split(Regex("\\s+")).firstOrNull()?.removeSurrounding("\"") ?: return null
        if (first == "/dev/null") return first
        return first.removePrefix("a/").removePrefix("b/")
    }

    private fun applyHunks(original: List<String>, hunks: List<Hunk>, target: String): List<String> {
        var current = original
        var delta = 0
        for (hunk in hunks) {
            val oldSeq = hunk.lines.filter { it.first != '+' }.map { it.second }
            val newSeq = hunk.lines.filter { it.first != '-' }.map { it.second }
            val expected = (hunk.oldStart - 1 + delta).coerceIn(0, current.size)
            val at = findSequence(current, oldSeq, expected)
            if (at < 0) throw FileToolException("patch does not apply cleanly to $target")
            current = current.subList(0, at) + newSeq + current.subList(at + oldSeq.size, current.size)
            delta += newSeq.size - oldSeq.size
        }
        return current
    }

    private fun findSequence(lines: List<String>, needle: List<String>, expected: Int): Int {
        if (needle.isEmpty()) return expected
        fun matches(at: Int): Boolean = at + needle.size <= lines.size && needle.indices.all { lines[at + it] == needle[it] }
        if (matches(expected)) return expected
        for (distance in 1..40) {
            if (expected - distance >= 0 && matches(expected - distance)) return expected - distance
            if (matches(expected + distance)) return expected + distance
        }
        return lines.indices.firstOrNull { matches(it) } ?: -1
    }

    private fun List<String>.dropTrailingEmpty(): List<String> =
        if (isNotEmpty() && last().isEmpty()) dropLast(1) else this

    private fun validateBrackets(text: String, name: String): String {
        val stack = ArrayList<Pair<Char, Int>>()
        val pairs = mapOf(')' to '(', ']' to '[', '}' to '{')
        var line = 1
        var quote: Char? = null
        var escaped = false
        for (ch in text) {
            if (ch == '\n') line++
            if (quote != null) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == quote) quote = null
                continue
            }
            when (ch) {
                '\'', '"' -> quote = ch
                '(', '[', '{' -> stack += ch to line
                ')', ']', '}' -> {
                    val open = pairs[ch]
                    if (stack.lastOrNull()?.first != open) return "invalid structure in $name: unexpected '$ch' at line $line"
                    stack.removeAt(stack.lastIndex)
                }
            }
        }
        return if (stack.isEmpty()) "basic bracket structure valid: $name (use the real compiler for authoritative validation)"
        else "invalid structure in $name: unclosed '${stack.last().first}' from line ${stack.last().second}"
    }

    private fun validatePythonShape(text: String, name: String): String {
        val bad = text.lines().mapIndexedNotNull { i, line ->
            if ((line.startsWith("def ") || line.startsWith("class ") || line.startsWith("if ") || line.startsWith("for ") || line.startsWith("while ") || line.startsWith("with ") || line.startsWith("try") || line.startsWith("except")) && !line.trimEnd().endsWith(":")) i + 1 else null
        }
        return if (bad.isEmpty()) "basic Python structure valid: $name (run python -m py_compile in Termux for authoritative validation)"
        else "possible Python syntax problem in $name: missing ':' at line ${bad.first()}"
    }

    private fun unifiedDiff(nameA: String, nameB: String, a: List<String>, b: List<String>, context: Int): String {
        if (a == b) return "files are identical"
        val max = 1_000
        if (a.size > max || b.size > max) return "files differ; line diff is limited to $max lines per file"
        var prefix = 0
        while (prefix < minOf(a.size, b.size) && a[prefix] == b[prefix]) prefix++
        var suffix = 0
        while (suffix < minOf(a.size - prefix, b.size - prefix) && a[a.size - 1 - suffix] == b[b.size - 1 - suffix]) suffix++
        val start = (prefix - context).coerceAtLeast(0)
        val rows = ArrayList<Pair<Char, String>>()
        for (n in start until prefix) rows += ' ' to a[n]
        for (n in prefix until a.size - suffix) rows += '-' to a[n]
        for (n in prefix until b.size - suffix) rows += '+' to b[n]
        val trailing = minOf(context, suffix)
        for (n in a.size - suffix until minOf(a.size, a.size - suffix + trailing)) rows += ' ' to a[n]
        val oldCount = rows.count { it.first != '+' }
        val newCount = rows.count { it.first != '-' }
        val oldStart = if (oldCount == 0) prefix else start + 1
        val newStart = if (newCount == 0) prefix else start + 1
        val out = StringBuilder("--- $nameA\n+++ $nameB\n")
        out.append("@@ -").append(oldStart).append(',').append(oldCount)
            .append(" +").append(newStart).append(',').append(newCount).append(" @@\n")
        for ((op, line) in rows) out.append(op).append(line).append('\n')
        return out.toString().trimEnd()
    }

    private fun zipFile(zip: ZipOutputStream, f: File, name: String) {
        zip.putNextEntry(ZipEntry(name))
        FileInputStream(f).use { it.copyTo(zip) }
        zip.closeEntry()
    }

    private fun readFullText(f: File): String {
        val maxBytes = TextDecoding.bytesFor(MAX_FILE_CHARS) + 8
        if (f.length() > maxBytes) {
            throw FileToolException("file is too large to edit safely (${f.length()} bytes); read it in pages and use exact smaller edits")
        }
        return decodeFile(f, MAX_FILE_CHARS)
    }

    private fun decodeFile(f: File, maxChars: Int): String {
        val maxBytes = TextDecoding.bytesFor(maxChars.coerceAtLeast(1)) + 8
        val bytes = ByteArray(minOf(f.length(), maxBytes.toLong()).toInt())
        FileInputStream(f).use { input ->
            var off = 0
            while (off < bytes.size) {
                val n = input.read(bytes, off, bytes.size - off)
                if (n < 0) break
                off += n
            }
            if (off < bytes.size) return TextDecoding.decode(bytes.copyOf(off)) ?: throw FileToolException("not a text file: ${display(f)}")
        }
        return TextDecoding.decode(bytes) ?: throw FileToolException("not a text file: ${display(f)}")
    }

    private fun walkFiles(start: File, includeHidden: Boolean = false, block: (File) -> Unit) {
        if (start.isFile) {
            if (isInside(start) && !isLink(start)) block(start)
            return
        }
        for (child in safeChildren(start).sortedBy { it.name.lowercase() }) {
            if (!includeHidden && child.name.startsWith(".") && child.name != ".github") continue
            if (child == backupRoot || child.path.startsWith(backupRoot.path + File.separator)) continue
            if (child.name in SKIP_DIRS) continue
            if (child.isDirectory && !isLink(child)) walkFiles(child, includeHidden, block)
            else if (child.isFile && !isLink(child)) block(child)
        }
    }

    private fun backupFiles(files: List<File>): File {
        val base = stampFormat.format(Instant.ofEpochMilli(now()).atZone(zone))
        var stamp = File(backupRoot, base)
        var suffix = 1
        while (stamp.exists()) {
            stamp = File(backupRoot, "$base-$suffix")
            suffix++
        }
        for (src in files.distinct()) {
            if (!isInside(src)) throw FileToolException("cannot back up outside the root")
            val dest = File(stamp, display(src))
            dest.parentFile?.mkdirs()
            copyTree(src, dest)
        }
        return stamp
    }

    private fun copyTree(src: File, dest: File, copyAll: Boolean = false) {
        if (src.isFile) {
            dest.parentFile?.mkdirs()
            Files.copy(src.toPath(), dest.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            return
        }
        if (copyAll) {
            copyAllTree(src, dest)
            return
        }
        walkFiles(src, includeHidden = true) { f ->
            val rel = f.path.removePrefix(src.path).trimStart(File.separatorChar)
            val out = File(dest, rel)
            out.parentFile?.mkdirs()
            Files.copy(f.toPath(), out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun copyAllTree(src: File, dest: File) {
        for (child in src.listFiles()?.sortedBy { it.name } ?: emptyList()) {
            if (isLink(child)) continue
            val out = File(dest, child.name)
            if (child.isDirectory) {
                copyAllTree(child, out)
            } else if (child.isFile) {
                out.parentFile?.mkdirs()
                Files.copy(child.toPath(), out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }

    private fun deleteTree(target: File, preserveTopLevel: Set<String> = emptySet()) {
        if (!target.exists()) return
        if (target.isFile) {
            target.delete()
            return
        }
        target.listFiles()?.forEach { child ->
            if (child.name !in preserveTopLevel) {
                child.walkBottomUp().forEach { it.delete() }
            }
        }
    }

    private fun resolve(path: String): File {
        val p = path.trim()
        if (p.isEmpty()) throw FileToolException("path is empty")
        val rel = when {
            p == storagePrefix -> ""
            p.startsWith("$storagePrefix/") -> p.substring(storagePrefix.length + 1)
            p.startsWith("/") || p.startsWith("\\") || File(p).isAbsolute ->
                throw FileToolException("path is outside the allowed root: $path")
            else -> p
        }
        val canon = try { File(rootDir, rel).canonicalFile } catch (e: Exception) { throw FileToolException("invalid path: $path") }
        if (!isInside(canon)) throw FileToolException("path is outside the allowed root: $path")
        return canon
    }

    private fun existing(path: String): File {
        val f = resolve(path)
        if (!Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)) throw FileToolException("not found: $path")
        return f
    }

    private fun existingFile(path: String): File {
        val f = existing(path)
        if (!f.isFile) throw FileToolException("not a file: $path")
        return f
    }

    private fun isInside(f: File): Boolean =
        f == rootDir || f.path.startsWith(rootDir.path + File.separator)

    private fun isInBackup(f: File): Boolean =
        f == backupRoot || f.path.startsWith(backupRoot.path + File.separator)

    private fun isLink(f: File): Boolean = Files.isSymbolicLink(f.toPath())

    private fun safeChildren(dir: File): List<File> =
        (dir.listFiles() ?: emptyArray()).filter { runCatching { isInside(it.canonicalFile) }.getOrDefault(false) }

    private fun display(f: File): String =
        f.path.removePrefix(rootDir.path).trimStart(File.separatorChar).replace(File.separatorChar, '/')

    private fun globMatcher(pattern: String): (String) -> Boolean {
        val parts = pattern.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("*") }
        val regexes = parts.map { part ->
            Regex(part.map { ch ->
                when (ch) {
                    '*' -> ".*"
                    '?' -> "."
                    else -> Regex.escape(ch.toString())
                }
            }.joinToString(""), RegexOption.IGNORE_CASE)
        }
        return { name -> regexes.any { it.matches(name) } }
    }

    private fun preview(text: String): String =
        text.replace(Regex("\\s+"), " ").let { if (it.length > 50) it.take(50) + "…" else it }

    companion object {
        const val BACKUP_DIR = ".OpenPhoneUseBackups"
        private const val DEFAULT_READ_CHARS = 300
        private const val MAX_LINES_PER_READ = 800
        private const val DEFAULT_SEARCH_RESULTS = 60
        private const val MAX_BATCH = 30
        private const val MAX_FILE_CHARS = 2_000_000
        private const val MAX_SEARCH_FILE_CHARS = 300_000
        private const val MAX_SEARCH_FILE_BYTES = 2_000_000L
        private const val MAX_SEARCH_FILES = 4_000
        private val SKIP_DIRS = setOf("build", ".gradle", ".git", ".idea", "node_modules", "__pycache__", ".OpenPhoneUseTrash", "LOST.DIR")
        private val DEPENDENCY_FILES = setOf(
            "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts", "gradle.properties",
            "package.json", "package-lock.json", "yarn.lock", "pnpm-lock.yaml", "requirements.txt", "pyproject.toml",
            "Cargo.toml", "pom.xml", "composer.json", "Gemfile", "go.mod", "CMakeLists.txt", "manifest.json",
        )
        private val CONFIG_FILES = setOf(
            "Makefile", "Dockerfile", ".gitignore", ".editorconfig", "tsconfig.json", "vite.config.js", "webpack.config.js",
            "AndroidManifest.xml", "settings.gradle.kts", "gradlew", "gradlew.bat",
        )
        private val LANGUAGE_EXTENSIONS = mapOf(
            "kt" to "Kotlin", "kts" to "Kotlin", "java" to "Java", "py" to "Python", "js" to "JavaScript",
            "ts" to "TypeScript", "cpp" to "C++", "cc" to "C++", "c" to "C", "h" to "C/C++ headers",
            "html" to "HTML", "css" to "CSS", "json" to "JSON", "xml" to "XML", "so" to "native library",
        )
    }
}
