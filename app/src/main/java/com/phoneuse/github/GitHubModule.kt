package com.phoneuse.github

import com.phoneuse.agent.ToolContext
import com.phoneuse.agent.ToolModule
import com.phoneuse.agent.ToolResult
import com.phoneuse.agent.UserGate
import com.phoneuse.agent.int
import com.phoneuse.agent.prop
import com.phoneuse.agent.requireStr
import com.phoneuse.agent.schema
import com.phoneuse.agent.str
import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import kotlinx.serialization.json.JsonObject

/** GitHub REST tools. The token itself is never exposed to the model; it is configured in settings and kept encrypted. */
internal class GitHubModule(private val github: GitHubClient?, private val gate: UserGate) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        val gh = github ?: return fail("GitHub is unavailable in this context")
        return try {
            when (name) {
                "github_status" -> ok(if (gh.hasToken()) gh.user() else "GitHub token is not configured. Add it in the app settings; never paste tokens into chat.")
                "github_list_repos" -> ok(gh.repos(args.int("limit") ?: 30))
                "github_read_file" -> ok(limit(gh.getFile(args.requireStr("repo"), args.requireStr("path"), args.str("ref"))))
                "github_write_file" -> {
                    val repo = args.requireStr("repo")
                    val path = args.requireStr("path")
                    val content = args.requireStr("content")
                    val message = args.requireStr("message")
                    val branch = args.str("branch") ?: "(repository default branch)"
                    val summary = "Write file in GitHub\nrepo: $repo\nbranch: $branch\npath: $path\ncommit: $message\ncontent preview:\n${clip(content)}"
                    if (!gate.confirm(RiskCategory.CHANGE, summary)) declined() else ok(
                        gh.putFile(repo, path, content, message, branch = args.str("branch"), sha = args.str("sha")),
                    )
                }
                "github_create_branch" -> {
                    val summary = "Create branch ${args.requireStr("branch")} in ${args.requireStr("repo")}"
                    if (!gate.confirm(RiskCategory.CHANGE, summary)) declined() else ok(gh.createBranch(args.requireStr("repo"), args.requireStr("branch"), args.str("from") ?: "main"))
                }
                "github_create_pr" -> {
                    val repo = args.requireStr("repo")
                    val title = args.requireStr("title")
                    val head = args.requireStr("head")
                    val base = args.str("base") ?: "main"
                    val body = args.str("body") ?: ""
                    val summary = "Create pull request\nrepo: $repo\nhead: $head\nbase: $base\ntitle: $title\nbody preview:\n${clip(body, 1200)}"
                    if (!gate.confirm(RiskCategory.SEND, summary)) declined() else ok(
                        gh.createPr(repo, title, head, base, body),
                    )
                }
                "github_dispatch_workflow" -> {
                    val repo = args.requireStr("repo")
                    val workflow = args.requireStr("workflow")
                    val ref = args.str("ref") ?: "main"
                    val summary = "Run GitHub Actions workflow\nrepo: $repo\nworkflow: $workflow\nref: $ref"
                    if (!gate.confirm(RiskCategory.CHANGE, summary)) declined() else ok(gh.dispatchWorkflow(repo, workflow, ref))
                }
                "github_workflow_runs" -> ok(gh.workflowRuns(args.requireStr("repo"), args.int("limit") ?: 10))
                "github_workflow_log" -> ok(limit(gh.runLogs(args.requireStr("repo"), args.requireStr("run_id"))))
                else -> fail("unknown tool $name")
            }
        } catch (e: GitHubException) {
            fail(e.message ?: "GitHub error")
        } catch (e: IllegalArgumentException) {
            fail("invalid arguments: ${e.message}")
        }
    }

    private fun ok(text: String) = ToolResult(limit(text), null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun limit(text: String) = if (text.length <= 24000) text else text.take(24000) + "\n… truncated"
    private fun clip(text: String, max: Int = 2000) = if (text.length <= max) text else text.take(max) + "\n… truncated ${text.length - max} characters"

    companion object {
        private val repo = prop("string", "Repository as owner/name.")
        private val path = prop("string", "File path inside the repository.")
        val SPECS = listOf(
            ToolSpec("github_status", "Check whether GitHub is configured and which account the encrypted token authenticates as.", schema()),
            ToolSpec("github_list_repos", "List repositories visible to the configured GitHub account, most recently updated first.", schema(props = mapOf("limit" to prop("integer", "Maximum repositories, 1-100 (default 30).")))),
            ToolSpec("github_read_file", "Read a UTF-8 text file from a GitHub repository through the official REST API.", schema(required = listOf("repo", "path"), props = mapOf("repo" to repo, "path" to path, "ref" to prop("string", "Branch, tag or commit (default repository default branch).")))),
            ToolSpec("github_write_file", "Create or update a file in a GitHub repository with a commit message. The user confirms before the write.", schema(required = listOf("repo", "path", "content", "message"), props = mapOf("repo" to repo, "path" to path, "content" to prop("string", "New UTF-8 file content."), "message" to prop("string", "Commit message."), "branch" to prop("string", "Target branch."), "sha" to prop("string", "Existing file sha when updating.")))),
            ToolSpec("github_create_branch", "Create a branch in a GitHub repository from another branch. The user confirms first.", schema(required = listOf("repo", "branch"), props = mapOf("repo" to repo, "branch" to prop("string", "New branch name."), "from" to prop("string", "Source branch (default main).")))),
            ToolSpec("github_create_pr", "Open a pull request. The user confirms before it is created.", schema(required = listOf("repo", "title", "head"), props = mapOf("repo" to repo, "title" to prop("string", "PR title."), "head" to prop("string", "Head branch."), "base" to prop("string", "Base branch (default main)."), "body" to prop("string", "PR body.")))),
            ToolSpec("github_dispatch_workflow", "Dispatch a GitHub Actions workflow on a ref. The user confirms first.", schema(required = listOf("repo", "workflow"), props = mapOf("repo" to repo, "workflow" to prop("string", "Workflow file name or id, such as ci.yml."), "ref" to prop("string", "Branch or ref (default main).")))),
            ToolSpec("github_workflow_runs", "List recent GitHub Actions runs with status, conclusion, branch and URL.", schema(required = listOf("repo"), props = mapOf("repo" to repo, "limit" to prop("integer", "Maximum runs (default 10).")))),
            ToolSpec("github_workflow_log", "Read a GitHub Actions run's job and step status summary for diagnosing build failures.", schema(required = listOf("repo", "run_id"), props = mapOf("repo" to repo, "run_id" to prop("string", "Numeric workflow run id.")))),
        )
    }
}
