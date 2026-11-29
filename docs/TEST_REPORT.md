# Relatório de Testes e Limitações Reais — OpenPhoneUse Advanced 1.0

## 1. Testes Automatizados Executados (Ambiente CI / VM Linux)

| Categoria | Comando / Suite | Resultado | Observações |
| --- | --- | --- | --- |
| Testes unitários Kotlin (upstream + novas fases) | `./gradlew testDebugUnitTest --console=plain` | **1.592 executados, 0 falhas, 0 erros** (1 skipped upstream) | Inclui `TermuxBridgeTest`, `AdvancedFileToolsTest`, `McpLegacySseTest`, `ConnectorsTest`, `ProjectWorkspaceTest`, `GitHubClientTest`, `BackgroundTaskStoreTest`, `MultiAgentAndMemoryTest`, `SecurityTest` e todos os testes originais (incluindo `ToolSpecsPinTest`). |
| Servidor MCP Termux (Python 3) | `python3 -m unittest discover -s termux-mcp-server -v` | **3 executados, 0 falhas** | Valida recusa de bind não-loopback (`0.0.0.0`), auth Bearer 401/200, `/health`, `/exec`, MCP Streamable HTTP (`initialize`, `tools/list`, `tools/call`). |
| Compilação Debug APK | `./gradlew assembleDebug` | **PASSOU** (`app-debug.apk`, 34 MB) | Compilação limpa com `compileSdk=37`, `targetSdk=36`, `minSdk=30`. |
| Compilação Release APK (R8 + ProGuard + Lint Vital + Assinatura) | `./gradlew assembleRelease` + `apksigner verify` | **PASSOU** (`app-release.apk`, 6.2 MB) | Assinado com certificado RSA 2048-bit fora do repositório; verificado com `apksigner verify`. |

## 2. Testes que Exigem Emulador ou Dispositivo Físico (Samsung Galaxy A54 ARM64 / Android 17)
Os itens abaixo **não podem ser executados em VM headless sem dispositivo Android físico** e devem ser validados diretamente no Galaxy A54:
1. Instalação real do APK (`com.phoneuse.advanced`) coexistindo ao lado do `com.phoneuse` v0.0.8.
2. Concessão de `AccessibilityService` e execução visual na tela do Android 17.
3. Execução do `termux-mcp-server/install.sh` e `termux-mcp` dentro do app Termux real + permissão `com.termux.permission.RUN_COMMAND`.
4. Comportamento de `AutonomousTaskService` (Foreground Service `dataSync`) sob Doze Mode / otimização de bateria da One UI Samsung com a tela desligada.
5. Autenticação real com provedores de IA (OpenAI / Anthropic / Gemini / OpenRouter) e PAT real do GitHub no aparelho.

## 3. Lista Honesta de Limitações Reais
- **Controle visual com tela bloqueada**: o Android não permite interação confiável via `AccessibilityService` com o aparelho bloqueado. Tarefas `UI_DEPENDENT` pausam automaticamente para `WAITING_SCREEN_UNLOCK`; apenas tarefas `HEADLESS` (Termux, MCP, GitHub, arquivos, código) continuam com a tela desligada.
- **MCP STDIO direto entre apps**: devido ao isolamento SELinux do Android, um app não pode iniciar binários arbitrários dentro do sandbox do Termux via STDIO puro. A solução funcional implementada é o `termux-mcp-server` autenticado em `127.0.0.1` via Streamable HTTP / SSE legado.
- **Storage Access Framework (SAF)**: o app utiliza `MANAGE_EXTERNAL_STORAGE` (já declarado no upstream) e diretórios autorizados em `AdvancedFileTools`; fluxos gráficos adicionais de picker SAF por pasta específica podem ser expandidos em versões futuras.
- **Chave de assinatura Release**: a chave usada para gerar o APK da release v1.0.0 foi mantida fora do repositório por segurança. Para atualizações futuras com a mesma assinatura via GitHub Actions, configure os secrets `RELEASE_STORE_B64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` e `RELEASE_KEY_PASSWORD` no repositório.
