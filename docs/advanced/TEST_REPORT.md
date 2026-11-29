# OpenPhoneUse Advanced 1.0.0-alpha1 — relatório de testes

Data: 2026-11-29
Ambiente automatizado: VM Linux, Android SDK 37, JDK 17.

## Testes automatizados executados

| Verificação | Resultado |
|---|---|
| `./gradlew :app:testDebugUnitTest` | 1582 testes, 0 falhas, 0 erros, 1 skipped |
| `./gradlew :app:lintDebug` | Sucesso; sem erro bloqueante |
| `./gradlew :app:assembleDebug` | Sucesso |
| `./gradlew :app:lintRelease` | Sucesso; sem erro bloqueante |
| `./gradlew :app:assembleRelease` assinado | Sucesso |
| Servidor MCP Python | initialize, `tools/list` com 7 ferramentas e `termux_exec` retornando stdout/stderr/exit code corretamente |

## Artefato debug verificado

- Arquivo: `app/build/outputs/apk/debug/app-debug.apk`
- Tamanho: 34 MiB
- SHA-256: `aeb82a41e1cec091acd9f8e8fe59ef2b17d1080f96571802b2b73c00d3871bcd`
- package: `com.superman295.openphoneuseadvanced`
- versionCode: `10001`
- versionName: `1.0.0-alpha1`
- minSdk: 30
- targetSdk: 36

## Novos testes adicionados

- `AdvancedFileToolsTest`: escrita/leitura/backup, patch unified, proteção zip-slip, análise de projeto, validação JSON/estrutural.
- `TermuxModuleTest`: classificação de risco de comandos e formatação de stdout/stderr/exit code.
- `ConnectorsTest` atualizado deliberadamente para permitir somente loopback HTTP e rejeitar `10.0.2.2` no conector MCP.

## Testes manuais/automatizados do servidor MCP

Comando local controlado:

```text
printf hello; printf err >&2; exit 3
```

Resultado observado:

- stdout: `hello`
- stderr: `err`
- exit_code: `3`

## Não testado nesta etapa

- Instalação/inicialização em aparelho físico ou emulador Android.
- Permissão real `com.termux.permission.RUN_COMMAND` no Galaxy A54.
- stdout/stderr reais através do Termux no Android (a implementação segue a API documentada, mas precisa de validação física).
- Foreground service sob minimização, Doze e restrições One UI.
- Autenticação real de provedores de IA no aparelho.
- GitHub com token real dentro do app Android.
- MCP local end-to-end dentro do Android (o servidor em si foi testado; a integração app↔Termux ainda precisa de aparelho).
- Multiagente, fila persistente e checkpoints: ainda não implementados, portanto não testados.

## Classificação dos testes exigidos

- Automatizados na VM: compilação, unit tests, lint, ferramentas de arquivo, servidor MCP Python.
- Emulador: pendente.
- Dispositivo físico Galaxy A54: pendente e obrigatório antes de uma versão estável.


## Artefato release assinado verificado

- Arquivo de build: `app/build/outputs/apk/release/app-release.apk`
- Cópia de entrega local da sessão: `/tmp/OpenPhoneUse-Advanced-1.0.0-alpha1.apk`
- Tamanho: 6,0 MiB
- SHA-256 do APK: `f39dcbc6a2cceb1410994caf91a6ea74cf4a48e78c5d72e2ada81323c9b030c3`
- Assinatura V2: válida
- Certificado SHA-256: `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`
- package/version: `com.superman295.openphoneuseadvanced`, `10001`, `1.0.0-alpha1`

A chave privada não foi commitada nem incluída no APK/repositório. Ela foi salva somente como segredo protegido do usuário para futuras sessões, após aprovação explícita.
