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
| Perfis multiagente | Hub avançado → Agents; `MultiAgentCoordinator` | modelos configurados | `agent_list` | **Parcial**; perfis, locks e coordenação existem, mas não há ainda ferramenta `agent_delegate` executando subtarefas em modelos separados |
| Memória avançada por escopo | Hub avançado → Memory; `ScopedMemoryStore` | armazenamento local | `scoped_memory_save/search/delete/export` | **Funcional/parcial**; escopos e busca lexical existem, sem memória semântica/embeddings ainda |
| Auditoria e segurança | Hub avançado → Security; `AuditLogStore`, `SecurityGuards` | armazenamento local | logs redigidos, `SecretRedactor`, `PromptInjectionGuard` | **Funcional/parcial**; nesta branch o executor passou a sanitizar saídas de ferramentas e registrar eventos de ferramentas; ainda precisa cobertura completa de testes e revisão adversarial |
| Interface avançada unificada | `AdvancedHubScreen` | Android/Compose | abas Projects, Termux, Background, Agents, GitHub, Memory, Security | **Funcional/parcial**; usa dados reais, mas está majoritariamente em inglês e ainda não possui navegação/tradução completas PT-BR/EN |
| CI/release GitHub Actions | `.github/workflows/` | secrets e permissões Actions | build/test/release | **Funcional/parcial**; release 1.0.0 existe, mas secrets de assinatura no Actions ainda exigem configuração autorizada |

## Escopo 2.0 — estado inicial honesto

| Funcionalidade 2.0 | Estado real |
|---|---|
| Auditoria/correção integral da 1.0.0 | **Em progresso** nesta branch; primeiras correções críticas aplicadas |
| Modos operacionais de raciocínio e orquestração avançada | **Não implementado** |
| Computadores remotos, SSH e workers distribuídos | **Não implementado** |
| Shizuku/ADB/logcat/OCR avançado | **Não implementado** |
| IDE profissional completo | **Não implementado** |
| Sistema de plugins/extensões | **Não implementado** |
| IA local/offline | **Não implementado** |
| Memória semântica/episódica/procedural de longo prazo | **Não implementado** |
| Módulo Minecraft Developer completo | **Parcial** apenas scaffold/empacotamento Bedrock simples |
| Voz/multimodal avançado | **Parcial** somente capacidades herdadas; escopo 2.0 não implementado |
| Geração profissional de documentos | **Não implementado** |
| API autenticada, webhooks e painel web | **Não implementado** |
| Automações persistentes avançadas | **Parcial** pela base de rotinas/background; escopo avançado não implementado |
| Controle de custo/performance por modelo | **Parcial/ausente**; há limites pontuais, não painel/estimativa completa |
| Interface reorganizada PT-BR/EN | **Não implementado** para o hub avançado |
| Assistente de setup guiado | **Não implementado** |
| Central de status/diagnóstico completa | **Parcial** via abas existentes; centro unificado ainda ausente |

## Lacunas críticas corrigidas nesta branch de continuação

1. Ferramentas GitHub de escrita (`create_repo`, `create_branch`, `put_file`, PR, issue e workflow dispatch) passaram a exigir confirmação do usuário antes de executar.
2. Comandos Termux classificados como modificadores passaram a exigir confirmação, além dos destrutivos e instalações.
3. Saídas de ferramentas passaram por `PromptInjectionGuard`/`SecretRedactor` antes de retornarem ao modelo e passaram a gerar eventos compactos de auditoria.
4. MCP plaintext ficou restrito a loopback real (`localhost`/`127.0.0.1`); `10.0.2.2` não é mais aceito como exceção.
5. Ferramentas avançadas de arquivos receberam proteção adicional contra escape por symlink durante indexação/arquivamento, limite de memória para edições exatas, IDs únicos de backup e parser XML mais restrito.

## Validação desta branch

- `:app:compileDebugKotlin` e `:app:compileDebugUnitTestKotlin`: aprovados.
- Testes completos da `main` antes das correções: aprovados.
- Testes direcionados novos/em andamento: `AdvancedFileToolsTest` e `SecurityTest`.
- Ainda não validado nesta branch: APK release, lint completo, emulador, dispositivo físico Galaxy A54/Termux.

## Próximos passos técnicos recomendados

1. Concluir testes/lint/build e abrir PR de continuação 2.0.
2. Implementar `agent_delegate` real com execução assíncrona limitada ou declarar formalmente a limitação atual.
3. Criar camada de internacionalização do hub avançado PT-BR/EN antes de expandir a UI.
4. Implementar diagnóstico central com estados reais de permissões, MCP, Termux, GitHub e background.
5. Só então adicionar SSH/workers remotos e plugins, mantendo confirmação granular e auditoria.
