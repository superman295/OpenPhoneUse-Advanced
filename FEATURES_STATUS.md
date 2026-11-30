# FEATURES_STATUS — OpenPhoneUse Advanced

Auditoria viva da versão 1.0.0 e ponto de controle da evolução 2.0. Estados:

- **Funcional**: implementado e integrado ao fluxo real do agente/UI; ainda pode exigir permissão ou dispositivo físico.
- **Parcial**: existe implementação real, mas há limitação relevante de integração, cobertura ou validação.
- **Não implementado**: não há implementação real utilizável.
- **Exige dispositivo**: só pode ser validado de ponta a ponta no Galaxy A54/Termux ou com permissões reais do Android.

## Matriz da base 1.0.0 auditada

| Funcionalidade | Local na UI/código | Dependências | Ferramentas associadas | Estado real |
|---|---|---|---|---|
| Automação visual original do Android | Chat/Assist; `ScreenToolSpecs`, `ToolExecutor` | Accessibility Service, tela desbloqueada | `open_app`, `tap`, `type_text`, gestos, `finish` | **Funcional**; herdada da base e coberta por testes unitários; controle visual com tela bloqueada não é prometido |
| Chat e provedores de IA existentes | telas originais de chat/configuração; `model/`, `auth/` | chaves/contas dos provedores | chamadas de modelo e tool calling nativo | **Funcional/parcial** conforme provedor configurado; exige credenciais reais para validação completa |
| Memória original | `chat/`, `MemoryModule` | armazenamento local | `remember`, `forget` | **Funcional** |
| Rotinas/automação original | `routine/`, `RoutineModule` | agendamento/permissões Android | `make_routine` | **Funcional/parcial**; validação física ainda necessária |
| Integração direta Termux RUN_COMMAND | Hub avançado → Termux; `TermuxBridge`, `TermuxModule` | Termux instalado, `allow-external-apps=true`, permissão Run Command | `termux_exec`, `termux_status`, processos/cancelamento | **Funcional**, mas **exige dispositivo** para teste ponta a ponta; comandos destrutivos, instalação e modificação agora exigem confirmação |
| Ponte HTTP local para Termux | Hub avançado → Termux; `termux-mcp-server/` | servidor Python no Termux, token local | executor HTTP autenticado | **Funcional/parcial**; testes de servidor unitários existem, integração física pendente |
| Cliente MCP universal | Connectors; `connectors/`, `mcp/` | servidor MCP local/HTTPS remoto, OAuth/token quando aplicável | ferramentas MCP dinâmicas entram no tool calling | **Funcional**; validação localhost já demonstrada na alpha; HTTP em loopback restrito a `localhost`/`127.0.0.1` |
| Servidor MCP complementar para Termux | `termux-mcp-server/server.py`, `install.sh` | Python no Termux | terminal/arquivos/Git/testes conforme servidor | **Funcional/parcial**; implementado, mas precisa nova auditoria de hardening e instalação real no Termux |
| Ferramentas avançadas de arquivos | Hub avançado/projetos; `AdvancedFileTools`, `AdvancedFileModule` | diretórios autorizados/armazenamento | leitura paginada, multi-edição, grep, símbolos, diff, patch, zip, backup, validação | **Funcional** com correções adicionais de segurança nesta branch: confinamento por symlink, limite para edição exata em memória, backups únicos e XML endurecido |
| Projetos e checkpoints | Hub avançado → Projects; `projects/`, `CodingModule` | armazenamento local | `project_create`, `project_list`, `project_checkpoint` | **Funcional/parcial**; gerencia workspace e checkpoints, mas ainda não é um IDE profissional completo |
| Motor de sessões de programação | `CodingSessionEngine`, `CodingModule` | modelo + ferramentas | `coding_plan_start`, `coding_step_update`, `coding_verify_record` | **Parcial**; registra plano/validação e orienta o agente, mas não é ainda um executor autônomo independente com correção compilável garantida |
| Suporte Minecraft Bedrock | `bedrock_scaffold`, `bedrock_package`, análise de projeto | estrutura JSON/JS/manifest | scaffold e empacotamento `.mcaddon` | **Funcional/parcial**; útil para projetos simples, sem suporte completo a C++/.so nem validação em jogo |
| Integração GitHub REST | Hub avançado → GitHub; `GitHubClient`, `GitHubModule` | PAT configurado | repos, branches, arquivos, PRs, issues, compare | **Funcional**; operações de escrita/PR/issue agora exigem confirmação explícita nesta branch |
| GitHub Actions/cloud builds | `GitHubModule` | workflow com `workflow_dispatch`, token com escopo adequado | listar runs, disparar workflow, logs, artefatos | **Funcional/parcial**; integração real, mas depende de workflow e permissões do repositório |
| Tarefas autônomas em segundo plano | Hub avançado → Background; `AutonomousTaskService`, `BackgroundTaskStore` | foreground service, WorkManager, rede, bateria | fila, checkpoints, pausa/cancelamento/recuperação | **Funcional/parcial**; arquitetura real e honesta quanto à tela bloqueada, mas precisa validação prolongada no aparelho físico |
| Perfis e delegação multiagente | Hub avançado → Agents; `MultiAgentCoordinator`, `SpecialistAgentExecutor` | modelos/provedores configurados | `agent_list`, `agent_delegate` | **Funcional/parcial**; delegação real com modelos, ferramentas filtradas, concorrência limitada, locks e limite de tokens implementada nesta branch. Especialista Android visual ainda indisponível; limite de custo em dólar ainda não é calculado |
| Memória avançada por escopo | Hub avançado → Memory; `ScopedMemoryStore` | armazenamento local | `scoped_memory_save/search/delete/export` | **Funcional/parcial**; escopos e busca lexical existem, sem memória semântica/embeddings ainda |
| Auditoria e segurança | Hub avançado → Security; `AuditLogStore`, `SecurityGuards` | armazenamento local | logs redigidos, `SecretRedactor`, `PromptInjectionGuard` | **Funcional/parcial**; nesta branch o executor passou a sanitizar saídas de ferramentas e registrar eventos de ferramentas; ainda precisa cobertura completa de testes e revisão adversarial |
| Interface avançada unificada | `AdvancedHubScreen` | Android/Compose | abas Status, Projects, Termux, Background, Agents, GitHub, Memory, Security | **Funcional/parcial**; usa dados reais e agora possui diagnóstico central e tradução PT-BR/EN dos principais controles do hub; parte das mensagens dinâmicas/técnicas ainda pode permanecer em inglês |
| CI/release GitHub Actions | `.github/workflows/` | secrets e permissões Actions | build/test/release | **Funcional/parcial**; release 1.0.0 existe, mas secrets de assinatura no Actions ainda exigem configuração autorizada |

## Escopo 2.0 — estado inicial honesto

| Funcionalidade 2.0 | Estado real |
|---|---|
| Auditoria/correção integral da 1.0.0 | **Em progresso** nesta branch; primeiras correções críticas aplicadas |
| Modos operacionais de raciocínio e orquestração avançada | **Funcional/parcial**; modos Rápido, Equilibrado, Avançado, Multiagente, Desenvolvimento, Autônomo e Personalizado agora alteram esforço, web search, orçamento de etapas e instruções operacionais reais. A criação dinâmica persistente de agentes especializados está implementada com confirmação e allowlist explícita; ainda não há seleção automática comprovadamente ideal de modelo nem debate formal multi-round |
| Computadores remotos, SSH e workers distribuídos | **Funcional/parcial**; perfis SSH, execução remota, upload/download SCP, monitoramento CPU/RAM/disco/processos e worker Python persistente de fila por arquivos estão implementados. Exige chave SSH configurada, fingerprint SHA256 verificado e validação real contra servidor físico/remoto; não há ainda painel distribuído, múltiplos workers coordenados ou recuperação avançada |
| Shizuku/ADB/logcat/OCR avançado | **Parcial**; `android_diagnostics`, `adb_exec`, `adb_logcat`, `shizuku_status` e `ocr_image` offline via ML Kit estão integrados. Exigem adb no Termux/depuração autorizada para ADB e imagem em armazenamento autorizado para OCR. Integração IPC direta com Shizuku, OCR de tela direta e automação por rotina demonstrada ainda não existem |
| IDE profissional completo | **Parcial/funcional inicial**; navegador/editor integrado no armazenamento autorizado com backup ao salvar e validação JSON/XML. Projetos, builds, terminal e Git continuam integrados por abas/ferramentas, mas ainda não há depurador, autocomplete/LSP ou editor visual avançado |
| Sistema de plugins/extensões | **Funcional/parcial**; plugins JSON declarativos instaláveis, ativáveis/removíveis e auditados estão implementados, incluindo catálogo Advanced Extensions com 10 extensões iniciais confiáveis. Não há assinatura de plugins, sandbox forte, permissões granulares por plugin nem API Kotlin/Java de extensão |
| IA local/offline | **Parcial/funcional inicial**; ferramentas reais detectam, instalam quando o repositório Termux oferece suporte, iniciam Ollama/llama.cpp em loopback, baixam modelo Ollama sob confirmação, testam `/models` e configuram o provider COMPATIBLE. Não há modelo embutido no APK, gerenciador gráfico completo ou garantia de tool calling em modelos locais |
| Memória semântica/episódica/procedural de longo prazo | **Funcional/parcial**; memórias escopadas persistem embeddings hashing locais de 256 dimensões, escopos EPISODIC/PROCEDURAL e painel com consulta, pesquisa, edição e exclusão. Não são embeddings neurais/transformer nem indexação vetorial persistente de arquivos de código |
| Módulo Minecraft Developer completo | **Parcial**; Bedrock scaffold/empacotamento existente foi ampliado com scaffold real C++/CMake para mods nativos, comando real de build Termux, exigência de `.so` compilado antes do pacote e detecção honesta de LeviLauncher. A ABI/injeção do LeviLauncher não é garantida sem documentação/validação real e ainda não há integração visual completa de instalação/launch |
| Voz/multimodal avançado | **Parcial** somente capacidades herdadas; escopo 2.0 não implementado |
| Geração profissional de documentos | **Funcional/parcial**; geração real de Markdown, HTML, CSV, DOCX/XLSX/PPTX Office Open XML mínimos e PDF textual simples integrada ao agente. Ainda não há templates avançados, editor visual, imagens embutidas, gráficos ou layout profissional completo |
| API autenticada, webhooks e painel web | **Funcional/parcial**; API HTTP local autenticada em loopback implementada com painel HTML, `/api/status`, `/api/tasks`, `/api/agents`, `/api/security`, pausa/cancelamento autenticado de tarefas e webhook autenticado `POST /api/webhooks/agent` que enfileira tarefas HEADLESS reais. Não há TLS nem exposição remota embutida por segurança; use tunnel/proxy próprio se necessário. Webhooks de saída assinados usam fila pequena persistente que sobrevive à morte do processo durante a janela de até 3 tentativas; entregas permanentemente falhas não são retentadas indefinidamente |
| Automações persistentes avançadas | **Funcional/parcial**; fila persistente agora tem prioridades, dependências entre tarefas, atraso inicial e recorrência configurável além de checkpoints/recuperação/pausa/cancelamento. Eventos arbitrários, estimativas precisas e sincronização distribuída avançada ainda não existem |
| Controle de custo/performance por modelo | **Parcial**; limites de tokens, modo rápido/raciocínio e orçamento opcional por agente com taxas configuráveis existem, mas não há catálogo automático de preços nem painel consolidado |
| Interface reorganizada PT-BR/EN | **Funcional/parcial**; hub reorganizado em seções Visão geral/Criar/Automatizar/Expandir/Sistema com sub-abas reais e tradução PT-BR/EN dos principais controles. A interface original e mensagens dinâmicas ainda não estão totalmente PT-BR/EN |
| Assistente de setup guiado | **Parcial/funcional inicial**; verifica provedor IA, Termux/RUN_COMMAND, acessibilidade, GitHub, MCP e API local, executa correção automática segura da API e separa ações que exigem permissão manual. Ainda não instala Termux nem concede permissões automaticamente porque o Android exige ação do usuário |
| Central de status/diagnóstico completa | **Funcional/parcial**; nova aba Status consolida IA, acessibilidade, Termux, GitHub, MCP, Google, background, agentes, memória e auditoria com recomendações acionáveis, mas ainda não executa autorreparo |

## Lacunas críticas corrigidas nesta branch de continuação

1. Ferramentas GitHub de escrita (`create_repo`, `create_branch`, `put_file`, PR, issue e workflow dispatch) passaram a exigir confirmação do usuário antes de executar.
2. Comandos Termux classificados como modificadores passaram a exigir confirmação, além dos destrutivos e instalações.
3. Saídas de ferramentas passaram por `PromptInjectionGuard`/`SecretRedactor` antes de retornarem ao modelo e passaram a gerar eventos compactos de auditoria.
4. MCP plaintext ficou restrito a loopback real (`localhost`/`127.0.0.1`); `10.0.2.2` não é mais aceito como exceção.
5. Ferramentas avançadas de arquivos receberam proteção adicional contra escape por symlink durante indexação/arquivamento, limite de memória para edições exatas, IDs únicos de backup e parser XML mais restrito.

## Validação desta branch

- `DocumentGeneratorTest`, `AdvancedAndroidSupportTest`, `PluginStoreTest`, `LocalSemanticEmbedderTest`, `LocalApiServerTest`, `NativeModScaffoldTest`, `SpecialistDelegationPolicyTest`, `PluginCatalogTest`, `LocalOcrValidationTest`, `DynamicAgentProfileTest`, `BackgroundTaskQueueAdvancedTest`, `CodeIndexStoreTest`, `BrowserJsTest`, `FallbackModelClientTest`, `CodeSecurityScannerTest` e testes ampliados de documentos/API/SSH/memória/webhooks: aprovados nos incrementos documentos/diagnóstico/plugins/memória semântica local.
- `RemoteServerStoreTest` e `RemoteSshSupportTest`: aprovados; cobrem persistência de perfis sem chaves/senhas, validação contra injeção em host/usuário, quoting shell, construção SSH BatchMode/StrictHostKeyChecking e protocolo do worker.
- `:app:testDebugUnitTest`: aprovado após os incrementos multiagente/i18n/status; será reexecutado integralmente antes do próximo PR/APK.
- `:app:lintDebug`: aprovado após os incrementos multiagente/i18n/status.
- `:app:assembleDebug`: aprovado após os incrementos multiagente/i18n/status.
- Testes completos da `main` antes das correções: aprovados.
- APK release assinado v2.0.0-alpha4 compilado nesta branch. Ainda não validado: emulador/dispositivo físico Galaxy A54/Termux e execução real contra APIs/provedores/SSH/ADB configurados pelo usuário.

## Próximos passos técnicos recomendados

1. Concluir testes/lint/build completos desta etapa e atualizar o PR de continuação 2.0.
2. Validar no aparelho físico a delegação visual do `android_specialist` já implementada nesta branch.
3. Implementar estimativa real de custo por provedor/modelo para enforcement de `maxCostUsd`.
4. Expandir PT-BR para mensagens dinâmicas restantes e interface original.
5. Validar SSH/worker contra um servidor real com chave no Galaxy A54/Termux; depois aprofundar workers distribuídos coordenados, Shizuku IPC direto, OCR e embeddings neurais quando houver base técnica real.
