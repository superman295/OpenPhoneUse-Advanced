package com.phoneuse.agent

import com.phoneuse.github.GitHubClient
import com.phoneuse.model.ToolSpec
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.io.File

/**
 * Exposes full GitHub REST API v3 & GitHub Actions cloud compilation workflows as native agent tools.
 */
internal class GitHubModule(
    private val client: GitHubClient,
    private val artifactsDir: File,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "github_list_repos" -> {
                    val repos = client.listRepos(args.int("per_page") ?: 20)
                    if (repos.isEmpty()) ok("No repositories found.")
                    else ok(repos.joinToString("\n") { "${it.fullName} [${if (it.isPrivate) "private" else "public"}] (${it.defaultBranch}) ${it.description}" })
                }
                "github_create_repo" -> {
                    val repo = client.createRepo(
                        name = args.requireStr("name"),
                        description = args.str("description") ?: "",
                        isPrivate = args.bool("private") ?: true,
                    )
                    ok("Created repo ${repo.fullName}: ${repo.htmlUrl}")
                }
                "github_create_branch" -> ok(
                    client.createBranch(
                        owner = args.requireStr("owner"),
                        repo = args.requireStr("repo"),
                        newBranch = args.requireStr("branch"),
                        fromBranch = args.str("from_branch") ?: "main",
                    ),
                )
                "github_get_file" -> {
                    val (sha, content) = client.getFile(
                        owner = args.requireStr("owner"),
                        repo = args.requireStr("repo"),
                        path = args.requireStr("path"),
                        ref = args.str("ref"),
                    )
                    ok("sha=$sha\n---\n${content.take(24_000)}")
                }
                "github_put_file" -> ok(
                    client.putFile(
                        owner = args.requireStr("owner"),
                        repo = args.requireStr("repo"),
                        path = args.requireStr("path"),
                        content = args.requireStr("content"),
                        message = args.requireStr("message"),
                        branch = args.str("branch") ?: "main",
                        sha = args.str("sha"),
                    ),
                )
                "github_compare" -> ok(
                    client.compareRefs(
                        owner = args.requireStr("owner"),
                        repo = args.requireStr("repo"),
                        base = args.requireStr("base"),
                        head = args.requireStr("head"),
                    ),
                )
                "github_create_pr" -> ok(
                    client.createPullRequest(
                        owner = args.requireStr("owner"),
                        repo = args.requireStr("repo"),
                        title = args.requireStr("title"),
                        body = args.str("body") ?: "",
                        head = args.requireStr("head"),
                        base = args.str("base") ?: "main",
                    ),
                )
                "github_issues" -> {
                    val action = args.str("action") ?: "list"
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    if (action == "create") {
                        ok(client.createIssue(owner, repo, args.requireStr("title"), args.str("body") ?: ""))
                    } else {
                        ok(client.listIssues(owner, repo, args.str("state") ?: "open"))
                    }
                }
                "github_actions_runs" -> {
                    val runs = client.listWorkflowRuns(args.requireStr("owner"), args.requireStr("repo"), args.int("per_page") ?: 10)
                    if (runs.isEmpty()) ok("No workflow runs found.")
                    else ok(runs.joinToString("\n") { "run=${it.id} ${it.name} [${it.status}/${it.conclusion ?: "-"}] branch=${it.branch} ${it.htmlUrl}" })
                }
                "github_actions_trigger" -> ok(
                    client.triggerWorkflow(
                        owner = args.requireStr("owner"),
                        repo = args.requireStr("repo"),
                        workflowFile = args.requireStr("workflow_file"),
                        ref = args.str("ref") ?: "main",
                    ),
                )
                "github_actions_logs" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val jobId = args.str("job_id")?.toLongOrNull()
                    val runId = args.str("run_id")?.toLongOrNull()
                    when {
                        jobId != null -> ok(client.getJobLogs(owner, repo, jobId))
                        runId != null -> ok(client.getWorkflowJobs(owner, repo, runId))
                        else -> fail("Provide run_id (to list jobs) or job_id (to fetch logs).")
                    }
                }
                "github_actions_artifacts" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val artifactId = args.str("artifact_id")?.toLongOrNull()
                    if (artifactId != null) {
                        val destName = args.str("filename") ?: "artifact_$artifactId.zip"
                        val dest = File(artifactsDir, destName)
                        ok(client.downloadArtifact(owner, repo, artifactId, dest))
                    } else {
                        val runId = args.str("run_id")?.toLongOrNull() ?: return fail("run_id or artifact_id is required")
                        val list = client.listArtifacts(owner, repo, runId)
                        if (list.isEmpty()) ok("No artifacts for run $runId.")
                        else ok(list.joinToString("\n") { "artifact=${it.id} name=${it.name} bytes=${it.sizeInBytes} expired=${it.expired}" })
                    }
                }
                else -> fail("unknown tool $name")
            }
        } catch (e: Exception) {
            fail(e.message ?: "GitHub request failed")
        }
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)

    companion object {
        private fun boolProp(desc: String) = buildJsonObject {
            put("type", JsonPrimitive("boolean"))
            put("description", JsonPrimitive(desc))
        }

        private fun intProp(desc: String) = buildJsonObject {
            put("type", JsonPrimitive("integer"))
            put("description", JsonPrimitive(desc))
        }

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "github_list_repos",
                "List GitHub repositories accessible with the configured PAT.",
                obj("per_page" to intProp("Max repos to list (default 20).")),
            ),
            ToolSpec(
                "github_create_repo",
                "Create a new GitHub repository.",
                obj(
                    "name" to str("Repository name."),
                    "description" to str("Repository description."),
                    "private" to boolProp("Private repo (default true)."),
                    required = listOf("name"),
                ),
            ),
            ToolSpec(
                "github_create_branch",
                "Create a new branch on a GitHub repository.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "branch" to str("New branch name."),
                    "from_branch" to str("Base branch (default main)."),
                    required = listOf("owner", "repo", "branch"),
                ),
            ),
            ToolSpec(
                "github_get_file",
                "Read a file directly from a GitHub repository.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "path" to str("File path in repo."),
                    "ref" to str("Optional branch/tag/SHA."),
                    required = listOf("owner", "repo", "path"),
                ),
            ),
            ToolSpec(
                "github_put_file",
                "Create or update a file and commit it directly to a GitHub branch.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "path" to str("File path in repo."),
                    "content" to str("Full file text content."),
                    "message" to str("Commit message."),
                    "branch" to str("Target branch (default main)."),
                    "sha" to str("Optional existing file SHA."),
                    required = listOf("owner", "repo", "path", "content", "message"),
                ),
            ),
            ToolSpec(
                "github_compare",
                "Compare two GitHub refs (branches/tags/SHAs) and list changed files.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "base" to str("Base ref."),
                    "head" to str("Head ref."),
                    required = listOf("owner", "repo", "base", "head"),
                ),
            ),
            ToolSpec(
                "github_create_pr",
                "Open a GitHub Pull Request.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "title" to str("PR title."),
                    "body" to str("PR description."),
                    "head" to str("Source branch."),
                    "base" to str("Target branch (default main)."),
                    required = listOf("owner", "repo", "title", "head"),
                ),
            ),
            ToolSpec(
                "github_issues",
                "List or create GitHub issues.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "action" to str("'list' (default) or 'create'."),
                    "state" to str("Issue state filter (open/closed/all)."),
                    "title" to str("Issue title (when action=create)."),
                    "body" to str("Issue body (when action=create)."),
                    required = listOf("owner", "repo"),
                ),
            ),
            ToolSpec(
                "github_actions_runs",
                "List recent GitHub Actions workflow runs (cloud builds/tests).",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "per_page" to intProp("Max runs to list (default 10)."),
                    required = listOf("owner", "repo"),
                ),
            ),
            ToolSpec(
                "github_actions_trigger",
                "Trigger a GitHub Actions workflow_dispatch build in the cloud.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "workflow_file" to str("Workflow filename, e.g. ci.yml."),
                    "ref" to str("Branch/tag to build (default main)."),
                    required = listOf("owner", "repo", "workflow_file"),
                ),
            ),
            ToolSpec(
                "github_actions_logs",
                "Inspect GitHub Actions jobs for a run_id, or fetch raw build logs for a job_id.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "run_id" to str("Workflow run ID to list jobs."),
                    "job_id" to str("Job ID to download raw logs."),
                    required = listOf("owner", "repo"),
                ),
            ),
            ToolSpec(
                "github_actions_artifacts",
                "List artifacts for a run_id or download a specific artifact_id (e.g. compiled APK zip).",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "run_id" to str("Workflow run ID to list artifacts."),
                    "artifact_id" to str("Artifact ID to download."),
                    "filename" to str("Optional local filename for downloaded zip."),
                    required = listOf("owner", "repo"),
                ),
            ),
        )
    }
}
