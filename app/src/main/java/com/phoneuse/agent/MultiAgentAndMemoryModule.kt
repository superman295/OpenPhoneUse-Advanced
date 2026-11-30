package com.phoneuse.agent

import com.phoneuse.memory.MemoryScope
import com.phoneuse.memory.ScopedMemoryStore
import com.phoneuse.model.ToolSpec
import com.phoneuse.multiagent.AgentProfile
import com.phoneuse.multiagent.AgentRole
import com.phoneuse.risk.RiskCategory
import com.phoneuse.multiagent.MultiAgentCoordinator
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Exposes multi-agent profiles/delegation and scoped memory (global, project, agent, decisions, solved issues)
 * as native agent tools.
 */
internal class MultiAgentAndMemoryModule(
    private val coordinator: MultiAgentCoordinator,
    private val memory: ScopedMemoryStore,
    private val delegateExecutor: (suspend (List<SpecialistAgentExecutor.Request>) -> String)? = null,
    private val gate: UserGate? = null,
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
                "agent_delegate" -> {
                    val executor = delegateExecutor
                        ?: return fail("agent_delegate is not available in this run (no configured model backend)")
                    val items = args["tasks"]?.jsonArray ?: return fail("tasks array is required")
                    val requests = items.map { el ->
                        val o = el.jsonObject
                        SpecialistAgentExecutor.Request(
                            agentId = o.requireStr("agent_id"),
                            title = o.str("title") ?: o.requireStr("prompt").take(60),
                            prompt = o.requireStr("prompt"),
                            targetFiles = o["target_files"]?.jsonArray?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }.orEmpty(),
                        )
                    }
                    if (requests.any { it.prompt.isBlank() }) fail("every delegated task requires a non-empty prompt")
                    else ok(executor(requests))
                }
                "agent_create" -> {
                    val id = args.requireStr("agent_id").trim().lowercase()
                    val role = runCatching { AgentRole.valueOf(args.requireStr("role").uppercase()) }.getOrElse {
                        return fail("role must be SUPERVISOR, PROGRAMMER, RESEARCHER, REVIEWER, TESTER, EXECUTOR, or ANDROID_SPECIALIST")
                    }
                    val allowed = args["allowed_tools"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                    if (allowed.isEmpty()) return fail("allowed_tools must be a non-empty array; use exact tool names or prefixes deliberately")
                    val description = "Create specialist agent '$id' role=$role tools=${allowed.joinToString()}. It can be used by future agent_delegate calls."
                    if (gate?.confirm(RiskCategory.CHANGE, description) == false) return declined()
                    val profile = coordinator.addProfile(
                        AgentProfile(
                            id = id,
                            role = role,
                            name = args.str("name")?.trim().orEmpty().ifBlank { id },
                            instructions = args.requireStr("instructions"),
                            allowedTools = allowed,
                            providerOverride = args.str("provider")?.trim()?.uppercase().orEmpty(),
                            modelOverride = args.str("model")?.trim().orEmpty(),
                            maxTokensPerRun = args.int("max_tokens") ?: 60_000,
                            maxToolCallsPerTurn = args.int("max_tool_calls") ?: 4,
                        ),
                    )
                    ok("Created specialist agent ${profile.id} (${profile.role}); it is available to future agent_delegate calls in this app installation.")
                }
                "agent_delete" -> {
                    val id = args.requireStr("agent_id")
                    if (gate?.confirm(RiskCategory.DELETE, "Delete custom specialist agent '$id'? Built-in agents cannot be deleted.") == false) return declined()
                    if (coordinator.deleteProfile(id)) ok("Deleted custom agent $id.") else fail("Custom agent not found: $id")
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
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        private fun intProp(description: String) = buildJsonObject {
            put("type", JsonPrimitive("integer"))
            put("description", JsonPrimitive(description))
        }

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("agent_list", "List configured specialist agents, their active models, states, and concurrency settings.", obj()),
            ToolSpec(
                "agent_delegate",
                "Delegate one or more bounded tasks to real specialist agents. Tasks run with profile-filtered tools, bounded concurrency, token/step limits, and optional file locks. Prefer programmer/reviewer/tester/researcher/executor; android_specialist visual delegation uses the exclusive UI mutex when available.",
                obj(
                    "tasks" to arr(
                        obj(
                            "agent_id" to str("Specialist id from agent_list (programmer, researcher, reviewer, tester, executor, supervisor)."),
                            "title" to str("Short task title."),
                            "prompt" to str("Complete delegated instruction with needed context and acceptance evidence."),
                            "target_files" to arr(str("Project-relative or absolute file path to lock during this task."), "Files this task may edit; used to prevent concurrent write conflicts."),
                            required = listOf("agent_id", "prompt"),
                        ),
                        "Delegated specialist tasks (1-4 recommended).",
                    ),
                    required = listOf("tasks"),
                ),
            ),
            ToolSpec(
                "agent_create",
                "Create a persistent custom specialist agent for future agent_delegate calls. Requires explicit tool allowlist and user confirmation. Use existing roles; visual android agents remain constrained by the exclusive UI mutex.",
                obj(
                    "agent_id" to str("Lowercase unique id, 3-41 chars."),
                    "name" to str("Display name."),
                    "role" to str("SUPERVISOR, PROGRAMMER, RESEARCHER, REVIEWER, TESTER, EXECUTOR, or ANDROID_SPECIALIST."),
                    "instructions" to str("Bounded specialist instructions."),
                    "allowed_tools" to arr(str("Exact tool name or prefix."), "Explicit tool allowlist."),
                    "provider" to str("Optional provider override."),
                    "model" to str("Optional model override."),
                    "max_tokens" to intProp("Maximum tokens per delegated run."),
                    "max_tool_calls" to intProp("Maximum tool calls per turn, 1-12."),
                    required = listOf("agent_id", "role", "instructions", "allowed_tools"),
                ),
            ),
            ToolSpec("agent_delete", "Delete a custom specialist agent after confirmation; built-ins can only be disabled.", obj("agent_id" to str("Custom agent id."), required = listOf("agent_id"))),
            ToolSpec(
                "scoped_memory_save",
                "Save a structured memory entry scoped to GLOBAL, PROJECT, AGENT, DECISION, SOLVED_ISSUE, EPISODIC, or PROCEDURAL.",
                obj(
                    "scope" to str("GLOBAL, PROJECT, AGENT, DECISION, SOLVED_ISSUE, EPISODIC, or PROCEDURAL."),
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
