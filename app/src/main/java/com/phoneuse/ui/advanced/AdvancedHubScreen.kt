package com.phoneuse.ui.advanced

import android.os.Environment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.phoneuse.app.AppGraph
import com.phoneuse.background.AutonomousTaskService
import com.phoneuse.background.TaskExecutionMode
import com.phoneuse.github.GitHubClient
import com.phoneuse.github.GitHubRepoInfo
import com.phoneuse.memory.MemoryScope
import com.phoneuse.termux.TermuxCommandRequest
import com.phoneuse.termux.TermuxStatus
import kotlinx.coroutines.launch
import java.io.File

private enum class HubTab(val label: String) {
    PROJECTS("Projects"),
    TERMUX("Termux"),
    BACKGROUND("Background"),
    AGENTS("Agents"),
    GITHUB("GitHub"),
    MEMORY("Memory"),
    SECURITY("Security"),
}

/**
 * Central Jetpack Compose hub for OpenPhoneUse Advanced 1.0.
 * Every control is backed by live AppGraph stores and services (zero mock/decorative buttons).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedHubScreen(
    onBack: () -> Unit,
    onOpenConnectors: () -> Unit,
    onRunPromptInChat: (String) -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = HubTab.entries

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("OpenPhoneUse Advanced Hub") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("Back") }
                },
                actions = {
                    TextButton(onClick = onOpenConnectors) { Text("MCP") }
                },
            )
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad),
        ) {
            ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
                tabs.forEachIndexed { idx, tab ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(tab.label) },
                    )
                }
            }
            when (tabs[selectedTab]) {
                HubTab.PROJECTS -> ProjectsTab(onRunPromptInChat)
                HubTab.TERMUX -> TermuxTab()
                HubTab.BACKGROUND -> BackgroundTab()
                HubTab.AGENTS -> AgentsTab()
                HubTab.GITHUB -> GitHubTab()
                HubTab.MEMORY -> MemoryTab()
                HubTab.SECURITY -> SecurityTab()
            }
        }
    }
}

@Composable
private fun ProjectsTab(onRunPromptInChat: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val projects by AppGraph.projects.projects.collectAsState()
    var name by remember { mutableStateOf("") }
    var dir by remember { mutableStateOf(File(Environment.getExternalStorageDirectory(), "PhoneUseProjects").absolutePath) }
    var repo by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { AppGraph.projects.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("New / Import Project", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Project name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = dir, onValueChange = { dir = it }, label = { Text("Local directory") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text("GitHub repo (optional owner/name)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                val rec = AppGraph.projects.createOrImport(name.ifBlank { "NewProject" }, dir, "", repo)
                                AppGraph.audit.record("TOOL", "project_create", "${rec.name} (${rec.type}) at ${rec.localDir}")
                                status = "Saved project '${rec.name}' (${rec.type})"
                                name = ""
                            }
                        }) { Text("Create / Import") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                val addonName = name.ifBlank { "MyBedrockAddon" }
                                val target = File(dir, addonName).absolutePath
                                val msg = AppGraph.codingEngine.scaffoldBedrockAddon(target, addonName, "Bedrock Add-on")
                                AppGraph.projects.createOrImport(addonName, target, "Minecraft Bedrock Add-on", repo)
                                status = msg
                            }
                        }) { Text("Scaffold Bedrock") }
                    }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(projects, key = { it.id }) { p ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${p.name} (${p.type})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(p.localDir, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    if (p.githubRepo.isNotBlank()) Text("GitHub: ${p.githubRepo}", style = MaterialTheme.typography.bodySmall)
                    Text("Languages: ${p.languages.joinToString().ifEmpty { "-" }} | Checkpoints: ${p.checkpoints.size}", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            onRunPromptInChat("Analyze project '${p.name}' at ${p.localDir} and summarize structure, dependencies, and next steps.")
                        }) { Text("Open in Agent") }
                        TextButton(onClick = { scope.launch { AppGraph.projects.delete(p.id) } }) { Text("Remove") }
                    }
                }
            }
        }
    }
}

@Composable
private fun TermuxTab() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<TermuxStatus?>(null) }
    var tokenInput by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("uname -a && python3 --version") }
    var output by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { status = AppGraph.termuxBridge.status() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Termux Direct Bridge", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val st = status
                    Text("Termux installed: ${st?.termuxInstalled ?: "..."} | RUN_COMMAND perm: ${st?.runCommandPermissionGranted ?: "..."}")
                    Text("HTTP Bridge (${st?.httpBridgeUrl ?: "http://127.0.0.1:18765"}): ${if (st?.httpBridgeReachable == true) "CONNECTED" else "OFFLINE"}")
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("Termux Bridge Bearer Token") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                if (tokenInput.isNotBlank()) {
                                    AppGraph.settings.writeSecret("termux_bridge_token", tokenInput.trim())
                                    AppGraph.audit.record("TERMUX", "save_token", "Updated encrypted Termux bridge token")
                                    tokenInput = ""
                                }
                                status = AppGraph.termuxBridge.status()
                            }
                        }) { Text("Save & Test") }
                        OutlinedButton(onClick = {
                            scope.launch { status = AppGraph.termuxBridge.status() }
                        }) { Text("Refresh Status") }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Direct Terminal Runner", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = command,
                        onValueChange = { command = it },
                        label = { Text("Shell command") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        enabled = !running && command.isNotBlank(),
                        onClick = {
                            scope.launch {
                                running = true
                                output = "Running..."
                                val res = runCatching {
                                    AppGraph.termuxBridge.execute(TermuxCommandRequest(command = command))
                                }.getOrElse { e ->
                                    output = "Error: ${e.message}"
                                    running = false
                                    return@launch
                                }
                                AppGraph.audit.record("TERMUX", "exec", "exit=${res.exitCode} cmd=$command")
                                output = res.formatForAgent()
                                running = false
                            }
                        },
                    ) { Text(if (running) "Running..." else "Execute in Termux") }
                    if (output.isNotBlank()) {
                        Text(output, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun BackgroundTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tasks by AppGraph.backgroundTasks.tasks.collectAsState()
    var title by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var headless by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) { AppGraph.backgroundTasks.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Persistent Background Task Queue", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Task title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = prompt, onValueChange = { prompt = it }, label = { Text("Autonomous task prompt") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = headless, onClick = { headless = true }, label = { Text("HEADLESS (Screen-off OK)") })
                        FilterChip(selected = !headless, onClick = { headless = false }, label = { Text("UI_DEPENDENT") })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = prompt.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    AppGraph.backgroundTasks.enqueue(
                                        title = title.ifBlank { prompt.take(36) },
                                        prompt = prompt,
                                        executionMode = if (headless) TaskExecutionMode.HEADLESS else TaskExecutionMode.UI_DEPENDENT,
                                    )
                                    AutonomousTaskService.start(context)
                                    title = ""
                                    prompt = ""
                                }
                            },
                        ) { Text("Enqueue & Start") }
                        OutlinedButton(onClick = { AutonomousTaskService.start(context) }) { Text("Resume Service") }
                    }
                }
            }
        }
        items(tasks, key = { it.id }) { t ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${t.title} [${t.status}]", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("${t.executionMode} | ${t.progressPercent}% | Checkpoints: ${t.checkpoints.size}", style = MaterialTheme.typography.bodySmall)
                    if (!t.lastError.isNullOrBlank()) Text("Note: ${t.lastError}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { scope.launch { AppGraph.backgroundTasks.pause(t.id) } }) { Text("Pause") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                AppGraph.backgroundTasks.resume(t.id)
                                AutonomousTaskService.start(context)
                            }
                        }) { Text("Resume") }
                        TextButton(onClick = { scope.launch { AppGraph.backgroundTasks.cancel(t.id) } }) { Text("Cancel") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentsTab() {
    val scope = rememberCoroutineScope()
    val cfg by AppGraph.multiAgent.settings.collectAsState()

    LaunchedEffect(Unit) { AppGraph.multiAgent.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Multi-Agent Orchestration", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Single-Agent Mode (lower cost)", modifier = Modifier.weight(1f))
                        Switch(
                            checked = cfg.singleAgentMode,
                            onCheckedChange = { enabled -> scope.launch { AppGraph.multiAgent.setSingleAgentMode(enabled) } },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Max concurrent agents (A54 tuned): ${cfg.maxConcurrentAgents}")
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { scope.launch { AppGraph.multiAgent.setMaxConcurrentAgents(cfg.maxConcurrentAgents - 1) } }) { Text("-") }
                        OutlinedButton(onClick = { scope.launch { AppGraph.multiAgent.setMaxConcurrentAgents(cfg.maxConcurrentAgents + 1) } }) { Text("+") }
                    }
                }
            }
        }
        items(cfg.profiles, key = { it.id }) { p ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("${p.name} (${p.state})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Switch(
                            checked = p.enabled,
                            onCheckedChange = { on -> scope.launch { AppGraph.multiAgent.updateProfile(p.id) { it.copy(enabled = on) } } },
                        )
                    }
                    Text(p.instructions, style = MaterialTheme.typography.bodySmall)
                    Text("Allowed tools: ${p.allowedTools.joinToString()}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun GitHubTab() {
    val scope = rememberCoroutineScope()
    var pat by remember { mutableStateOf("") }
    var repos by remember { mutableStateOf<List<GitHubRepoInfo>>(emptyList()) }
    var status by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("GitHub API & Cloud Builds", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = pat,
                        onValueChange = { pat = it },
                        label = { Text("GitHub Personal Access Token (stored in Keystore)") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                if (pat.isNotBlank()) {
                                    AppGraph.settings.writeSecret(GitHubClient.SECRET_NAME, pat.trim())
                                    AppGraph.audit.record("GITHUB", "save_pat", "Saved encrypted GitHub PAT")
                                    pat = ""
                                }
                                runCatching { AppGraph.github.listRepos(15) }.fold(
                                    onSuccess = {
                                        repos = it
                                        status = "Loaded ${it.size} repositories."
                                    },
                                    onFailure = { status = "Error: ${it.message}" },
                                )
                            }
                        }) { Text("Save & Load Repos") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                runCatching { AppGraph.github.listRepos(15) }.fold(
                                    onSuccess = {
                                        repos = it
                                        status = "Loaded ${it.size} repositories."
                                    },
                                    onFailure = { status = "Error: ${it.message}" },
                                )
                            }
                        }) { Text("Refresh") }
                    }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(repos, key = { it.fullName }) { r ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(r.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("${if (r.isPrivate) "Private" else "Public"} | branch: ${r.defaultBranch}", style = MaterialTheme.typography.bodySmall)
                    if (r.description.isNotBlank()) Text(r.description, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun MemoryTab() {
    val scope = rememberCoroutineScope()
    val entries by AppGraph.scopedMemory.entries.collectAsState()
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var selectedScope by remember { mutableStateOf(MemoryScope.GLOBAL) }

    LaunchedEffect(Unit) { AppGraph.scopedMemory.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Scoped Memory (Global / Project / Agent / Decisions)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(MemoryScope.GLOBAL, MemoryScope.PROJECT, MemoryScope.DECISION, MemoryScope.SOLVED_ISSUE).forEach { sc ->
                            FilterChip(selected = selectedScope == sc, onClick = { selectedScope = sc }, label = { Text(sc.name) })
                        }
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("Content") }, modifier = Modifier.fillMaxWidth())
                    Button(
                        enabled = title.isNotBlank() && content.isNotBlank(),
                        onClick = {
                            scope.launch {
                                AppGraph.scopedMemory.save(selectedScope, title, content)
                                title = ""
                                content = ""
                            }
                        },
                    ) { Text("Save Scoped Memory") }
                }
            }
        }
        items(entries, key = { it.id }) { e ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("[${e.scope}] ${e.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(e.content, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { scope.launch { AppGraph.scopedMemory.delete(e.id) } }) { Text("Delete") }
                }
            }
        }
    }
}

@Composable
private fun SecurityTab() {
    val scope = rememberCoroutineScope()
    val events by AppGraph.audit.events.collectAsState()

    LaunchedEffect(Unit) { AppGraph.audit.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Security, Keystore & Audit Trail", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("• Credentials stored encrypted via Android Keystore (SecretBox).", style = MaterialTheme.typography.bodySmall)
                    Text("• SecretRedactor active on all audit events and logs.", style = MaterialTheme.typography.bodySmall)
                    Text("• PromptInjectionGuard active on untrusted tool/file outputs.", style = MaterialTheme.typography.bodySmall)
                    Text("• Termux local HTTP bridge restricted strictly to 127.0.0.1.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { scope.launch { AppGraph.audit.clear() } }) { Text("Clear Audit Log") }
                }
            }
        }
        items(events) { ev ->
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text("[${ev.category}] ${ev.action} (${if (ev.allowed) "OK" else "BLOCKED"})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Text(ev.detail, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}
