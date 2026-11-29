# OpenPhoneUse Advanced — documentação técnica

## Identidade do aplicativo

- `applicationId`: `com.superman295.openphoneuseadvanced`
- Nome visível: `OpenPhoneUse Advanced`
- Versão atual: `1.0.0-alpha1` (`versionCode 10001`)
- O identificador próprio permite coexistir com o OpenPhoneUse original (`com.phoneuse`).
- O namespace interno Kotlin permanece `com.phoneuse` para preservar a arquitetura upstream e facilitar futuras sincronizações.

## Base preservada

O projeto mantém a base upstream `joungminsung/OpenPhoneUse` em `v0.0.8` + `54a3ef0`, incluindo licença MIT e créditos. As capacidades novas foram adicionadas sem remover o controle visual, rotinas, memória, widgets, conectores e provedores originais.

## Integração Termux

Arquivos principais:

- `app/src/main/java/com/phoneuse/termux/TermuxBridge.kt`
- `app/src/main/java/com/phoneuse/termux/TermuxModule.kt`
- `app/src/main/java/com/phoneuse/termux/TermuxJobCenter.kt`

A integração usa a API pública `com.termux.RUN_COMMAND`:

1. O app envia um intent explícito para `com.termux.app.RunCommandService`.
2. O comando roda como `app-shell` em segundo plano, sem abrir uma sessão visual.
3. O comando do usuário é gravado em arquivo temporário dentro de `$HOME/.openphoneuse` via base64 para evitar expansão acidental de shell.
4. Um PID do shell é registrado para cancelamento/timeout por melhor esforço.
5. stdout, stderr, exit code e erro do Termux retornam por `PendingIntent` mutável para um receiver explícito e não exportado.

Ferramentas expostas ao agente:

- `termux_run`: executa e aguarda um comando, com cwd, stdin, timeout e rótulo.
- `termux_start`: inicia comando longo assíncrono e devolve id.
- `termux_status`: lista ou consulta estado/stdout/stderr/exit code.
- `termux_cancel`: solicita encerramento.

Segurança:

- Sem root.
- Exige instalação do Termux e permissão Android `com.termux.permission.RUN_COMMAND`.
- Comandos com `rm -rf`, formatação, escrita de disco, instalação/atualização/remoção de pacotes, alterações recursivas de permissões, reboot/shutdown passam por confirmação do usuário.
- Cancelamento é melhor esforço: processos filhos que se desacoplarem podem continuar fora do controle do Android.

## Servidor MCP complementar para Termux

Diretório: `termux-mcp-server/`

Implementa um servidor MCP local em Python usando Streamable HTTP POST:

- bind padrão somente em `127.0.0.1:8765`;
- token bearer obrigatório em `~/.openphoneuse-mcp-token` com modo `0600`;
- ferramentas: `termux_exec`, `read_file`, `write_file`, `list_dir`, `search_content`, `git`, `project_info`;
- instalador `install.sh` e documentação em `termux-mcp-server/README.md`.

O servidor não é exposto publicamente por padrão. Não usar `--host 0.0.0.0`.

## Cliente MCP

O cliente upstream já implementava Streamable HTTP, JSON/SSE, OAuth PKCE, dynamic client registration, refresh, descoberta dinâmica, múltiplos servidores e integração de schemas ao tool calling.

Alteração Advanced:

- HTTP sem TLS é aceito somente para `localhost` e `127.0.0.1`.
- `10.0.2.2` não é aceito no conector MCP do aparelho físico porque não é loopback do Android fora do emulador; endpoints OpenAI-compatible locais continuam seguindo a política separada existente.
- Credenciais em URL (`user:pass@host`) continuam proibidas.
- Servidores remotos continuam exigindo HTTPS.

## Ferramentas avançadas de arquivos

Arquivos principais:

- `app/src/main/java/com/phoneuse/files/AdvancedFileTools.kt`
- `app/src/main/java/com/phoneuse/agent/DevFileModule.kt`

Ferramentas reais adicionadas:

- `read_file`, `read_files`
- `write_file`, `write_files`, `edit_file`
- `search_content`
- `diff_files`, `apply_patch`
- `zip_files`, `unzip_file`
- `backup_files`, `restore_backup`
- `analyze_project`
- `validate_file`

Propriedades:

- confinamento no armazenamento compartilhado autorizado;
- canonical paths e rejeição de escape por `..`/symlink;
- proteção contra zip-slip dentro do diretório de destino;
- backups automáticos antes de sobrescrita, patch e restore;
- leitura paginada com números de linha para arquivos grandes;
- busca recursiva por texto/regex ignorando diretórios de build/dependências;
- validação estrita de JSON/XML e validação estrutural básica de linguagens, com orientação para validação autoritativa via compilador no Termux.

## GitHub

Arquivos principais:

- `app/src/main/java/com/phoneuse/github/GitHubClient.kt`
- `app/src/main/java/com/phoneuse/github/GitHubModule.kt`

Ferramentas reais adicionadas:

- `github_status`
- `github_list_repos`
- `github_read_file`
- `github_write_file`
- `github_create_branch`
- `github_create_pr`
- `github_dispatch_workflow`
- `github_workflow_runs`
- `github_workflow_log`

O token é configurado na tela Connectors → GitHub e salvo pelo `SettingsStore`/`SecretBox` existente. Ele nunca é enviado ao modelo nem aparece nas ferramentas. Escopo recomendado: fine-grained PAT limitado aos repositórios necessários, com permissões de contents/actions conforme uso.

Writes, branches, PRs e dispatches passam por confirmação do usuário.

## Execução em segundo plano

Arquivo principal:

- `app/src/main/java/com/phoneuse/background/AgentForegroundService.kt`

Cada execução de agente inicia um foreground service `dataSync` enquanto está ativa. Isso melhora a elegibilidade do processo para continuar trabalho não visual quando o app é minimizado.

Limitação técnica real: isso não é uma garantia de execução eterna. Android pode matar o processo por bateria/memória, e alguns dispositivos aplicam restrições adicionais. O controle visual continua dependendo do AccessibilityService e de condições de tela permitidas pelo Android; o app não promete operar visualmente com tela bloqueada.

Ainda não implementado: fila persistente de tarefas de desenvolvimento com checkpoints, pausa/retomada e recuperação completa após morte do processo.

## Build e release

- CI faz unit tests, lint debug/release, assembleDebug e publica `app-debug.apk` como artifact.
- Workflow de release usa secrets GitHub:
  - `RELEASE_KEYSTORE_BASE64`
  - `RELEASE_STORE_PASSWORD`
  - `RELEASE_KEY_ALIAS`
  - `RELEASE_KEY_PASSWORD`
- O certificado esperado foi atualizado para a chave Advanced gerada neste desenvolvimento.
- A chave não está no repositório nem no código-fonte.

## Testes implementados nesta etapa

- Suite JVM existente completa.
- Novos testes de `AdvancedFileTools`: escrita/leitura/backup, patch, zip-slip, análise e validação.
- Novos testes de classificação de risco e formatação da saída Termux.
- Teste manual automatizado do servidor MCP Python: initialize, tools/list (7 ferramentas) e execução com stdout/stderr/exit code reais.

## Limitações reais nesta alpha

1. Termux não pôde ser testado em dispositivo físico na VM; exige teste no Galaxy A54 com Termux instalado.
2. Permissão `RUN_COMMAND` e comportamento de second plano dependem do Android/One UI.
3. STDIO MCP direto não é implementado porque o Android não permite stdin/stdout arbitrário entre processos de apps como em desktop sem root. A alternativa funcional é o servidor local autenticado.
4. A arquitetura multiagente completa, memória por agente/projeto e interface dedicada de projetos/agentes ainda não estão implementadas.
5. A fila persistente com checkpoints e retomada após processo morto ainda não está implementada.
6. Não há teste end-to-end de instalação/inicialização em emulador ou aparelho físico nesta etapa.
