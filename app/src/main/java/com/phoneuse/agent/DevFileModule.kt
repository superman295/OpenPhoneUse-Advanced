package com.phoneuse.agent

import com.phoneuse.files.AdvancedFileTools
import com.phoneuse.files.FileToolException
import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Development-oriented file tools: reading, writing, exact multi-edit, content search, unified diffs/patches,
 * archives, backups, project analysis and local validation. Writes are confined to shared storage and automatically
 * backed up where overwriting is possible.
 */
internal class DevFileModule(private val files: AdvancedFileTools?, private val gate: UserGate) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        val tools = files ?: return fail("all-files access permission is required")
        return try {
            when (name) {
                "read_file" -> ok(
                    tools.readText(
                        args.requireStr("path"),
                        offset = args.int("offset") ?: 0,
                        maxChars = args.int("max_lines") ?: 300,
                        lineNumbers = args.bool("line_numbers") ?: true,
                    ),
                )
                "read_files" -> ok(tools.readMany(strings(args, "paths"), args.int("max_lines") ?: 300))
                "write_file" -> ok(
                    tools.writeText(
                        args.requireStr("path"),
                        args.requireStr("content"),
                        append = args.bool("append") ?: false,
                        backup = args.bool("backup") ?: true,
                    ),
                )
                "write_files" -> ok(writeMany(tools, args))
                "edit_file" -> ok(tools.replaceText(args.requireStr("path"), replacements(args), backup = args.bool("backup") ?: true))
                "search_content" -> ok(
                    tools.searchContent(
                        args.requireStr("query"),
                        under = args.str("under") ?: "",
                        regex = args.bool("regex") ?: false,
                        include = args.str("include") ?: "*",
                        contextLines = args.int("context_lines") ?: 0,
                        maxResults = args.int("max_results") ?: 60,
                    ),
                )
                "diff_files" -> ok(tools.diffFiles(args.requireStr("left"), args.requireStr("right"), args.int("context") ?: 3))
                "apply_patch" -> {
                    val patch = args.requireStr("patch")
                    val deletions = deletedPatchTargets(patch)
                    if (deletions.isNotEmpty()) {
                        val summary = "Apply patch that deletes files:\n" + deletions.joinToString("\n")
                        if (!gate.confirm(RiskCategory.DELETE, summary)) {
                            ToolResult("DECLINED by user", null, null, null)
                        } else {
                            ok(tools.applyPatch(patch))
                        }
                    } else {
                        ok(tools.applyPatch(patch))
                    }
                }
                "zip_files" -> ok(tools.zipPaths(strings(args, "paths"), args.requireStr("target")))
                "unzip_file" -> ok(tools.unzipArchive(args.requireStr("archive"), args.requireStr("target_dir")))
                "backup_files" -> ok(tools.backup(strings(args, "paths")))
                "restore_backup" -> {
                    val summary = "Restore backup ${args.requireStr("backup_path")} over ${args.requireStr("target")}"
                    if (!gate.confirm(RiskCategory.CHANGE, summary)) {
                        ToolResult("DECLINED by user", null, null, null)
                    } else {
                        ok(tools.restore(args.requireStr("backup_path"), args.requireStr("target")))
                    }
                }
                "analyze_project" -> ok(tools.analyzeProject(args.requireStr("path")))
                "validate_file" -> ok(tools.validate(args.requireStr("path")))
                else -> fail("unknown tool $name")
            }
        } catch (e: FileToolException) {
            fail(e.message ?: "file error")
        } catch (e: IllegalArgumentException) {
            fail("invalid arguments: ${e.message}")
        }
    }

    private fun writeMany(tools: AdvancedFileTools, args: JsonObject): String {
        val rows = objectArray(args, "files")
        if (rows.size > 30) throw IllegalArgumentException("at most 30 files per call")
        return rows.joinToString("\n") { row ->
            val path = row.str("path") ?: throw IllegalArgumentException("files[].path required")
            val content = row.str("content") ?: throw IllegalArgumentException("files[].content required")
            tools.writeText(path, content, backup = true)
        }
    }

    private fun deletedPatchTargets(patch: String): List<String> {
        val lines = patch.lines()
        return lines.indices.mapNotNull { i ->
            if (lines[i].startsWith("+++ /dev/null") && i > 0 && lines[i - 1].startsWith("--- ")) {
                lines[i - 1].removePrefix("--- ").trim().removePrefix("a/")
            } else {
                null
            }
        }
    }

    private fun replacements(args: JsonObject): List<Pair<String, String>> =
        objectArray(args, "replacements").map { row ->
            val old = row.str("old") ?: throw IllegalArgumentException("replacements[].old required")
            val new = row.str("new") ?: throw IllegalArgumentException("replacements[].new required")
            old to new
        }

    private fun objectArray(args: JsonObject, key: String): List<JsonObject> = when (val v = args[key]) {
        is JsonArray -> v.map { it as? JsonObject ?: throw IllegalArgumentException("$key must be objects") }
        else -> throw IllegalArgumentException("$key must be an array")
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.content

    private fun strings(args: JsonObject, key: String): List<String> = args.strings(key)

    private fun ok(output: String) = ToolResult(output, null, null, null)
    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null)

    companion object {
        private val pathProp = prop("string", "Path under /storage/emulated/0; either absolute with that prefix or relative to shared storage.")
        private val contentProp = prop("string", "UTF-8 text content.")
        private val stringArray = arr(str(), "Array of strings.")
        private val fileWriteArray = arr(
            obj("path" to pathProp, "content" to contentProp, required = listOf("path", "content")),
            "Files to write.",
        )
        private val replacementArray = arr(
            obj("old" to prop("string", "Exact text to replace."), "new" to prop("string", "Replacement text."), required = listOf("old", "new")),
            "Exact replacements applied in order.",
        )

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "read_file",
                "Read a UTF-8 text/source file with line numbers. Use offset and max_lines for large files instead of loading everything.",
                schema(
                    required = listOf("path"),
                    props = mapOf(
                        "path" to pathProp,
                        "offset" to prop("integer", "Zero-based line offset (default 0)."),
                        "max_lines" to prop("integer", "Maximum lines to return (default 300, cap 800)."),
                        "line_numbers" to prop("boolean", "Include line numbers (default true)."),
                    ),
                ),
            ),
            ToolSpec(
                "read_files",
                "Read multiple small source files in one call, each with line numbers. Use for related files instead of many separate calls.",
                schema(required = listOf("paths"), props = mapOf("paths" to stringArray, "max_lines" to prop("integer", "Maximum lines per file (default 300)."))),
            ),
            ToolSpec(
                "write_file",
                "Create or overwrite a UTF-8 file, or append when append=true. Existing files are backed up automatically by default.",
                schema(
                    required = listOf("path", "content"),
                    props = mapOf(
                        "path" to pathProp,
                        "content" to contentProp,
                        "append" to prop("boolean", "Append instead of overwrite (default false)."),
                        "backup" to prop("boolean", "Back up an existing file first (default true)."),
                    ),
                ),
            ),
            ToolSpec(
                "write_files",
                "Create or overwrite multiple UTF-8 files in one call. Existing files are backed up automatically.",
                schema(required = listOf("files"), props = mapOf("files" to fileWriteArray)),
            ),
            ToolSpec(
                "edit_file",
                "Apply ordered exact-text replacements in one file. Safer than rewriting whole files; every replacement must match at least once. Existing content is backed up automatically.",
                schema(required = listOf("path", "replacements"), props = mapOf("path" to pathProp, "replacements" to replacementArray, "backup" to prop("boolean", "Back up first (default true)."))),
            ),
            ToolSpec(
                "search_content",
                "Recursively search file contents by plain text or regex, with optional glob filter and context lines. Skips build folders, dependencies and binary/oversized files.",
                schema(
                    required = listOf("query"),
                    props = mapOf(
                        "query" to prop("string", "Plain text or regex to find."),
                        "under" to prop("string", "Directory to search in (default shared storage root)."),
                        "regex" to prop("boolean", "Treat query as a regular expression (default false)."),
                        "include" to prop("string", "Comma-separated file-name globs such as *.kt,*.java or * (default)."),
                        "context_lines" to prop("integer", "Context lines around each hit (default 0)."),
                        "max_results" to prop("integer", "Maximum matching locations (default 60)."),
                    ),
                ),
            ),
            ToolSpec(
                "diff_files",
                "Show a unified line diff between two text files, useful before overwriting or reviewing generated changes.",
                schema(required = listOf("left", "right"), props = mapOf("left" to pathProp, "right" to pathProp, "context" to prop("integer", "Context lines (default 3)."))),
            ),
            ToolSpec(
                "apply_patch",
                "Apply a unified diff patch to text files inside shared storage. Supports multiple files and hunks; affected files are backed up first. A patch that fails to match is not partially applied to that file.",
                schema(required = listOf("patch"), props = mapOf("patch" to prop("string", "Unified diff text with ---/+++ file headers and @@ hunks."))),
            ),
            ToolSpec(
                "zip_files",
                "Create a zip archive from files or directories inside shared storage.",
                schema(required = listOf("paths", "target"), props = mapOf("paths" to stringArray, "target" to pathProp)),
            ),
            ToolSpec(
                "unzip_file",
                "Extract a zip archive into a directory inside shared storage, rejecting entries that escape the allowed root.",
                schema(required = listOf("archive", "target_dir"), props = mapOf("archive" to pathProp, "target_dir" to pathProp)),
            ),
            ToolSpec(
                "backup_files",
                "Copy files or directories into a timestamped backup folder under .OpenPhoneUseBackups.",
                schema(required = listOf("paths"), props = mapOf("paths" to stringArray)),
            ),
            ToolSpec(
                "restore_backup",
                "Restore a file or directory from .OpenPhoneUseBackups over a target path. The user is asked to confirm; the overwritten target is backed up first.",
                schema(required = listOf("backup_path", "target"), props = mapOf("backup_path" to pathProp, "target" to pathProp)),
            ),
            ToolSpec(
                "analyze_project",
                "Analyze a project directory: file counts, size, likely languages, dependency manifests and build/config files. Use before planning code changes.",
                schema(required = listOf("path"), props = mapOf("path" to pathProp)),
            ),
            ToolSpec(
                "validate_file",
                "Validate a source/config file locally when possible. JSON and XML are parsed strictly; common languages get basic structural checks. Use termux_run with the real compiler/interpreter for authoritative validation.",
                schema(required = listOf("path"), props = mapOf("path" to pathProp)),
            ),
        )
    }
}
