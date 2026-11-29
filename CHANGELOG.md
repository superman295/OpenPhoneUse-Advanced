# Changelog — OpenPhoneUse Advanced

All notable changes in **OpenPhoneUse Advanced** relative to upstream [joungminsung/OpenPhoneUse](https://github.com/joungminsung/OpenPhoneUse) (`v0.0.8` / commit `54a3ef0`, MIT License).

## [1.0.0] - 2026-11-29

### Identity & Coexistence
- Separate `applicationId` (`com.phoneuse.advanced`), `versionCode = 100`, `versionName = "1.0.0"`, allowing installation side-by-side with the original `com.phoneuse` v0.0.8 app.
- Preserved original MIT license, credits, UI, AccessibilityService, providers, routines, widgets, and 1,500+ upstream unit tests.

### Direct Termux Integration (No Root)
- Added `TermuxCommandBridge` (`http://127.0.0.1:18765` authenticated loopback bridge + `com.termux.RUN_COMMAND` fallback via `TermuxResultReceiver`).
- Added `TermuxRiskClassifier` with confirmation gating for destructive commands and package installs, plus `TermuxModule` (`termux_exec`, `termux_processes`, `termux_process_logs`, `termux_cancel`, `termux_status`).

### Universal MCP Client & Termux MCP Server
- Upgraded `McpClient`, `McpServer`, and `Connectors` with legacy SSE fallback, authenticated `http://localhost` / `http://127.0.0.1` support, per-server timeouts, custom headers, and built-in `TERMUX` MCP preset.
- Built zero-dependency Python 3 `termux-mcp-server/` (`server.py`, `install.sh`, `test_server.py`, `README.md`) exposing 12 tools (shell, files, search, git, tests) strictly bound to `127.0.0.1` with Bearer token auth.

### Advanced File System & Autonomous Coding Environment
- Added `AdvancedFileTools` & `AdvancedFileModule` (15 tools: multi-file read, line-ranged read, edit, multi-edit, regex grep, symbol search, diff, unified patch, zip/unzip with Zip-Slip protection, project analysis, backups/restore, syntax validation).
- Added `ProjectWorkspaceStore`, `CodingSessionEngine`, and `CodingModule` (plan tracking, infinite-loop guard, build/test completion gate, Minecraft Bedrock add-on scaffolding & `.mcaddon` packaging).

### Full GitHub Integration & Cloud Compilation
- Added `GitHubClient` (official REST API v3) and `GitHubModule` (12 tools: repos, branches, file read/commit, compare, PRs, issues, GitHub Actions runs/trigger/job logs/artifact download).
- Updated `.github/workflows/ci.yml` to upload `OpenPhoneUse-Advanced-debug-apk`.

### Persistent Background Execution
- Added `AutonomousTaskService` (`foregroundServiceType="dataSync"`), `BackgroundTaskWorker` (WorkManager recovery), `BackgroundTaskStore`, and `BackgroundTaskModule`.
- Explicitly separates `HEADLESS` (runs with screen off) from `UI_DEPENDENT` (pauses safely to `WAITING_SCREEN_UNLOCK`), with battery guard (<10%), network recovery, checkpoints, and crash recovery.

### Multi-Agent Architecture & Scoped Memory
- Added `MultiAgentCoordinator` with 7 specialist agents (Supervisor, Programador, Pesquisador, Revisor, Testador, Executor, Especialista Android), Single-Agent cost-saving mode, concurrency limit tuned for Galaxy A54 ARM64, per-file edit locks, and exclusive AccessibilityService visual mutex.
- Added `ScopedMemoryStore` (Global, Project, Agent, Decisions, Solved Issues) with selective keyword retrieval and JSON export/import.

### UI Hub & Security
- Added `AdvancedHubScreen` (7 live Compose tabs accessible from the navigation drawer: Projects, Termux, Background, Agents, GitHub, Memory, Security).
- Added `SecretRedactor`, `PromptInjectionGuard`, and `AuditLogStore` with Android Keystore (`SecretBox`) secret storage.
