# OpenPhoneUse Advanced — Status de desenvolvimento

Data da auditoria inicial: 2026-11-29
Repositório de trabalho: `superman295/OpenPhoneUse-Advanced`
Base upstream auditada: `joungminsung/OpenPhoneUse`, release estável mais recente `v0.0.8` mais o commit `54a3ef0` (`main` posterior à release). A release publicada mais recente continua sendo `v0.0.8`; não existe versão pública mais nova nesta data.

## 1. Auditoria da base original

### Arquitetura encontrada

- Aplicativo Android nativo em Kotlin, Jetpack Compose, coroutines, DataStore, SQLite JDBC nos testes e WorkManager/Glance para widgets.
- 286 arquivos Kotlin de produção e 178 arquivos de teste.
- Pacotes principais: `agent`, `service`, `screen`, `model`, `mcp`, `connectors`, `memory`, `files`, `routine`, `ui`, `widget`.
- O controle visual usa `PhoneUseAccessibilityService`, leitura da árvore de acessibilidade, captura de tela, overlay e ferramentas como tap/type/scroll/batch.
- O loop de agente já possui tool calling, streaming, compactação de contexto, helper interno (`delegate`), política de confirmação e proteção contra texto de terceiros.
- A base já contém rotinas, memória, widgets, resumo diário, notificações, uso de API, conector Google e cliente MCP.

### Provedores de IA existentes

- OpenAI por assinatura ChatGPT ou API key usando Responses API.
- Anthropic Claude.
- Grok/xAI via API compatível com Chat Completions.
- Gemini via endpoint OpenAI-compatible do Google.
- Endpoint OpenAI-compatible configurável, incluindo servidores locais como Ollama/LM Studio.
- Não há ainda configuração independente por agente nem orquestração multiagente completa.

### MCP existente

- Cliente MCP real sobre Streamable HTTP (`2025-06-18`), com respostas JSON ou SSE.
- Descoberta dinâmica de `tools/list` e execução por `tools/call`.
- OAuth com PKCE, registro dinâmico e refresh token.
- Vários servidores simultâneos, cache de ferramentas, limite por servidor, confirmação para ferramentas de risco.
- Interface de conectores permite adicionar, testar, ativar/desativar e remover servidores.
- Limitações encontradas:
  - `Connectors.isAllowedUrl` exige HTTPS para todos os servidores, inclusive localhost, apesar de `network_security_config.xml` já permitir cleartext somente para `localhost`, `127.0.0.1` e `10.0.2.2`.
  - Não há transporte STDIO direto, o que é esperado no Android sem root; a alternativa correta é um bridge local via Termux ou localhost autenticado.
  - Não existe ainda um servidor MCP complementar específico para Termux neste repositório.

### Arquivos existentes

- Ferramentas seguras confinadas a `/storage/emulated/0`: listar, pesquisar por nome, info, mkdir, mover, copiar, renomear e lixeira recuperável.
- Há proteção contra symlink, operações em lote e confirmação para exclusão.
- Limitações encontradas: não há leitura/escrita de texto, edição multi-arquivo, busca por conteúdo/regex, diff/patch, zip/unzip, backup/restore, validação de sintaxe ou indexação de projetos.

### Execução em segundo plano existente

- Há WorkManager/Glance para widgets e rotinas; alarmes, geofences, boot receiver e execução adiada de rotinas.
- O agente principal não possui ainda uma fila persistente genérica de tarefas de desenvolvimento com checkpoints, pausa/retomada/cancelamento e recuperação de processo.
- Não se deve prometer controle visual com tela bloqueada: o Android restringe interação e captura nesse estado.

### Segurança existente

- Segredos criptografados por `SecretBox`/armazenamento seguro da aplicação.
- Confirmações para ações de dinheiro, segurança, exclusão, envio e alterações.
- Política anti-prompt-injection: texto de terceiros reduz autoridade de instruções e reforça confirmações.
- Limitação: ainda não há auditoria unificada de ações de desenvolvimento nem isolamento por projeto.

## 2. Lacunas em relação ao OpenPhoneUse Advanced solicitado

1. Integração direta com Termux ausente.
2. Ferramentas avançadas de arquivos e projetos ausentes.
3. Servidor MCP de Termux ausente.
4. Integração GitHub dedicada ausente.
5. Fila persistente de tarefas autônomas ausente.
6. Orquestração multiagente configurável ausente (existe apenas helper interno simples).
7. Área de projetos e relatórios técnicos ausente.
8. Interface específica para terminal/projetos/agentes/tarefas ausente.
9. Suporte prático a localhost MCP incompleto pela validação HTTPS-only.
10. APK/release ainda não validados neste fork.

## 3. Preparação executada

- Repositório `superman295/OpenPhoneUse-Advanced` já existia e continha a base upstream preservada; ele será usado em vez de criar um segundo fork.
- Branch de trabalho: `devin/openphoneuse-advanced-phase1`.
- `settings.gradle.kts` recebeu apenas uma correção de infraestrutura de build: uso do espelho Maven Central do Google e reordenação do Gradle Plugin Portal para evitar erro HTTP 429 intermitente de `repo.maven.apache.org`.
- Nenhuma funcionalidade foi alterada antes da validação baseline.

## 4. Validação baseline

Status: concluída com sucesso.

- Primeira tentativa falhou por resolução de plugin/artefato causada por rate limit HTTP 429 do Maven Central.
- Após espelho Maven, a resolução avançou.
- O Android SDK não existia na VM; command line tools, platform `android-37.0`, build-tools `37.0.0`, platform-tools e emulator foram instalados em `/home/ubuntu/android-sdk`.
- `./gradlew :app:assembleDebug` concluiu com `BUILD SUCCESSFUL` em 1m32s.
- APK baseline debug: `app/build/outputs/apk/debug/app-debug.apk`, 34 MiB, SHA-256 `a29b0addad30b5898c677a7a610c77ff1bede801c844276f3f4e3b1a05f7b337`.
- Esta validação confirma que a base upstream compila antes das alterações funcionais.

## 5. Decisões técnicas iniciais

- Não modificar o repositório oficial upstream.
- Manter licença MIT, créditos e histórico upstream.
- Implementar Termux por `com.termux.RUN_COMMAND`, sem root, com confirmação para comandos perigosos.
- Permitir MCP HTTP somente para loopback/emulador; servidores remotos continuam exigindo HTTPS.
- Preferir compilação de APK em GitHub Actions e uso do celular apenas como cliente/controlador.
- Novas capacidades devem ser ferramentas reais integradas ao `ToolRegistry`, não botões decorativos.

## 6. Problemas conhecidos

- O app upstream está majoritariamente em inglês/coreano; a interface ainda não tem português brasileiro completo.
- STDIO MCP direto não é viável como no desktop por isolamento de processos do Android; será oferecido indiretamente quando possível via Termux/localhost.
- Testes de Termux, notificações, tela bloqueada e integração física exigem o Galaxy A54 do usuário.

## 7. Próximos passos imediatos

1. Concluir compilação baseline e registrar hash/artefato.
2. Implementar integração Termux (`termux_run`, `termux_start`, `termux_status`, `termux_cancel`).
3. Liberar MCP loopback com regras de segurança.
4. Implementar ferramentas avançadas de arquivos.
5. Adicionar testes unitários e atualizar pins de ferramentas deliberadamente.

## 8. Implementação alpha realizada nesta branch

### Concluído em código

- Integração direta com Termux via `RUN_COMMAND` implementada com ferramentas `termux_run`, `termux_start`, `termux_status` e `termux_cancel`.
- Execução usa modo background `app-shell`, cwd configurável, stdin, timeout, captura real de stdout/stderr/exit code e cancelamento por melhor esforço.
- Comandos potencialmente destrutivos ou de modificação de sistema passam por confirmação.
- Ferramentas avançadas de arquivos implementadas: leitura/escrita múltipla, edição exata, regex/conteúdo recursivo, diff, patch unified, zip/unzip com proteção zip-slip, backup/restore, análise de projeto e validação local básica.
- Cliente MCP passou a aceitar HTTP apenas em `localhost`/`127.0.0.1`; HTTPS continua obrigatório para servidores remotos. `10.0.2.2` foi rejeitado no conector por não ser loopback em aparelho físico.
- Servidor MCP Python para Termux criado em `termux-mcp-server/`, com autenticação bearer, bind loopback, instalador e documentação.
- Integração GitHub implementada com token criptografado no app e ferramentas de repositório, arquivo, branch, PR e Actions.
- Tela Connectors ganhou gerenciamento de token GitHub sem expor o token ao modelo/chat.
- Foreground service de execução ativa adicionado para melhorar continuidade de trabalho não visual quando o app é minimizado.
- Aplicativo passou a usar `com.superman295.openphoneuseadvanced`, `versionName 1.0.0-alpha1`, permitindo coexistência com o original.
- CI passou a publicar APK debug como artifact; workflow de release foi adaptado para nome/certificado Advanced.
- Documentação técnica e manual em português criados em `docs/advanced/`.

### Correções importantes durante implementação

- Interpolação Kotlin de `$HOME`/`$$` no script Termux corrigida.
- O id interno do job passou a ser o mesmo id enviado ao Termux, permitindo cancelamento.
- O modo background correto (`RUN_COMMAND_BACKGROUND=true`) foi adicionado após verificação das constantes atuais do Termux.
- Proteção zip-slip foi reforçada para impedir escape do diretório de destino, não apenas da raiz de armazenamento.
- `URLEncoder` foi ajustado para API compatível com minSdk 30.
- Nomes de repositório GitHub são validados como `owner/name` antes de compor URLs.

### Validação já executada

- `./gradlew :app:compileDebugKotlin`: sucesso.
- `./gradlew :app:testDebugUnitTest`: sucesso antes da alteração final de lint; suíte JVM completa passou, incluindo testes existentes e novos testes de arquivos/Termux.
- Servidor MCP Python testado localmente com initialize, `tools/list` (7 ferramentas) e `termux_exec`, retornando stdout `hello`, stderr `err` e exit code `3` corretamente.
- `./gradlew :app:assembleDebug`: sucesso.
- `./gradlew :app:lintDebug`: sucesso.
- `./gradlew :app:testDebugUnitTest`: 1582 testes, 0 falhas, 0 erros, 1 skipped.
- `./gradlew :app:lintRelease`: sucesso.
- `./gradlew :app:assembleRelease`: sucesso com APK assinado.
- APK release verificado: 6,0 MiB, SHA-256 `f39dcbc6a2cceb1410994caf91a6ea74cf4a48e78c5d72e2ada81323c9b030c3`, certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`.

### Não implementado nesta alpha

- Arquitetura multiagente completa configurável com Supervisor/Programador/Revisor/Testador independentes.
- Memória separada por projeto/agente e recuperação seletiva completa.
- Interface dedicada de projetos/terminal/agentes/tarefas em Compose.
- Fila persistente de tarefas com checkpoints, pausa/retomada e recuperação após morte do processo.
- Testes físicos de Termux, segundo plano, instalação e inicialização no Galaxy A54.
- Servidor MCP STDIO direto, por restrição real de isolamento do Android sem root.

### Próximos passos técnicos recomendados

1. Validar no Galaxy A54: instalação, primeiro uso, permissão Termux, stdout/stderr, servidor MCP local, token GitHub e foreground service.
2. Criar projeto/registry persistente e interface de projetos.
3. Implementar fila persistente com checkpoints e retomada.
4. Implementar orquestração multiagente real e memória por agente/projeto.
5. Acrescentar testes instrumentados/emulador e teste físico documentado.
