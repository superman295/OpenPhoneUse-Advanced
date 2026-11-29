package com.phoneuse.agent

import com.phoneuse.memory.MemoryScope
import com.phoneuse.memory.ScopedMemoryStore
import com.phoneuse.model.ToolSpec
import com.phoneuse.multiagent.MultiAgentCoordinator
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * Exposes multi-agent profiles/delegation and scoped memory (global, project, agent, decisions, solved issues)
 * as native agent tools.
 */
internal class MultiAgentAndMemoryModule(
    private val coordinator: MultiAgentCoordinator,
    private val memory: ScopedMemoryStore,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "agent_list" -> {
                    val cfg = coordinator.load()
                    ok(
                        "single_agent_mode=${cfg.singleAgentMode}, max_concurrent=${cfg.maxConcurrentAgents}\n" +
                            cfg.profiles.joinToString("\n") { p ->
                                "[${p.id}] ${p.name} (${p.state}, enabled=${p.enabled}) model=${p.modelOverride.ifEmpty { "default" }} tools=${p.allowedTools.size}"
                            },
                    )
                }
                "scoped_memory_save" -> {
                    val scope = runCatching { MemoryScope.valueOf(args.requireStr("scope").uppercase()) }
                        .getOrDefault(MemoryScope.GLOBAL)
                    val title = args.requireStr("title")
                    val content = args.requireStr("content")
                    val scopeId = args.str("scope_id") ?: ""
                    val tags = args["tags"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                    val entry = memory.save(scope, title, content, scopeId, tags)
                    ok("Saved ${entry.scope} memory ${entry.id}: ${entry.title}")
                }
                "scoped_memory_search" -> {
                    val query = args.str("query") ?: ""
                    val scope = args.str("scope")?.let { runCatching { MemoryScope.valueOf(it.uppercase()) }.getOrNull() }
                    val scopeId = args.str("scope_id")
                    val hits = memory.retrieveRelevant(query, scope, scopeId)
                    if (hits.isEmpty()) ok("No matching scoped memories.")
                    else ok(hits.joinToString("\n\n") { e ->
                        "[${e.id}] (${e.scope}${if (e.scopeId.isNotEmpty()) ":${e.scopeId}" else ""}) ${e.title}\n${e.content}"
                    })
                }
                "scoped_memory_delete" -> {
                    val deleted = memory.delete(args.requireStr("memory_id"))
                    if (deleted) ok("Deleted memory.") else fail("Memory not found.")
                }
                "scoped_memory_export" -> ok(memory.exportJson())
                else -> fail("unknown tool $name")
            }
        } catch (e: Exception) {
            fail(e.message ?: "multi-agent/memory error")
        }
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("agent_list", "List configured specialist agents, their active models, states, and concurrency settings.", obj()),
            ToolSpec(
                "scoped_memory_save",
                "Save a structured memory entry scoped to GLOBAL, PROJECT, AGENT, DECISION, or SOLVED_ISSUE.",
                obj(
                    "scope" to str("GLOBAL, PROJECT, AGENT, DECISION, or SOLVED_ISSUE."),
                    "title" to str("Short searchable title."),
                    "content" to str("Concise factual note or decision."),
                    "scope_id" to str("Optional project ID or agent ID."),
                    "tags" to arr(str("Tag"), "Optional search tags."),
                    required = listOf("scope", "title", "content"),
                ),
            ),
            ToolSpec(
                "scoped_memory_search",
                "Selectively retrieve relevant memories by keywords and scope to save tokens.",
                obj(
                    "query" to str("Keywords to search."),
                    "scope" to str("Optional scope filter."),
                    "scope_id" to str("Optional project or agent ID."),
                ),
            ),
            ToolSpec(
                "scoped_memory_delete",
                "Delete a scoped memory entry by ID.",
                obj("memory_id" to str("Memory ID."), required = listOf("memory_id")),
            ),
            ToolSpec("scoped_memory_export", "Export all scoped memories as portable JSON.", obj()),
        )
    }
}
