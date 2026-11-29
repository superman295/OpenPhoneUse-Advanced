# OpenPhoneUse Advanced — manual de uso (alpha)

## Instalação

1. Baixe o APK `OpenPhoneUse-Advanced` da release ou do artifact de CI.
2. Instale no Galaxy A54. O aplicativo usa identificador próprio e pode coexistir com o OpenPhoneUse original.
3. Abra o app e configure acessibilidade, notificações e provedor de IA como no aplicativo original.
4. Para ferramentas de desenvolvimento local, instale também o Termux.

> Esta é uma alpha. Não desinstale a versão original até validar as funções essenciais no seu aparelho.

## Configurar Termux

1. Instale e abra o Termux uma vez.
2. No Android, permita que o OpenPhoneUse Advanced execute comandos no Termux quando a permissão `Run Command` for solicitada.
3. Peça no chat, por exemplo:

   ```text
   rode no Termux: python3 --version
   ```

O agente tem as ferramentas:

- `termux_run` para executar e aguardar;
- `termux_start` para processos longos;
- `termux_status` para acompanhar;
- `termux_cancel` para cancelar.

Comandos de instalação ou remoção pedem confirmação. Nem todo comando pode ser morto completamente se criar processos independentes.

## Instalar o servidor MCP local do Termux

No Termux, copie a pasta `termux-mcp-server` do repositório e execute:

```sh
cd termux-mcp-server
sh install.sh
python3 ~/openphoneuse-mcp/termux_mcp_server.py --host 127.0.0.1 --port 8765
```

Depois, no aplicativo:

1. Abra **Connectors**.
2. Adicione o servidor:

   ```text
   http://127.0.0.1:8765/mcp
   ```

3. Abra **Manage** no servidor e cole o token de:

   ```sh
   cat ~/.openphoneuse-mcp-token
   ```

4. Toque em **Test**. O esperado é um servidor com 7 ferramentas.

O servidor escuta apenas em loopback e exige bearer token. Não o execute com `--host 0.0.0.0`.

## Configurar GitHub

1. Gere um GitHub personal access token. Prefira fine-grained token limitado aos repositórios necessários.
2. Permissões típicas:
   - Contents: read/write para arquivos, branches e commits;
   - Pull requests: read/write para PRs;
   - Actions: read/write para disparar e acompanhar workflows.
3. No app, abra **Connectors → GitHub**.
4. Cole o token no campo protegido e salve.

O token fica criptografado no aparelho e não é enviado ao modelo. Não cole tokens no chat.

## Usar ferramentas de arquivos e programação

Exemplos de pedidos:

```text
analise o projeto em /storage/emulated/0/MeuProjeto
```

```text
leia os arquivos principais e proponha uma correção
```

```text
aplique a correção, rode os testes no Termux e mostre stdout e stderr
```

```text
crie backup antes de modificar esses arquivos
```

O agente pode ler/editar múltiplos arquivos, aplicar patches, comparar arquivos, criar/extrair zips, validar JSON/XML e usar o Termux para validação real com compiladores.

## Segundo plano

Quando uma tarefa de IA está ativa, o app usa um foreground service para aumentar a chance de continuar trabalho não visual com o app minimizado.

Limitações:

- Android pode interromper o processo por bateria/memória.
- Recomenda-se permitir atividade em segundo plano e, se desejar, remover otimização de bateria para o app.
- Controle visual depende do AccessibilityService e das restrições reais da tela/bloqueio.
- A retomada completa de tarefa após morte do processo ainda não está implementada nesta alpha.

## Segurança recomendada

- Não cole tokens no chat.
- Use tokens GitHub com escopo mínimo.
- Confirme comandos destrutivos somente depois de ler o comando exibido.
- Mantenha backups antes de alterações grandes.
- Não execute o servidor MCP fora de localhost.
- Revise PRs e commits antes de publicar trabalho sensível.

## Problemas conhecidos da alpha

- Termux, foreground service e permissões precisam ser validados no Galaxy A54 físico.
- A área visual de projetos/agentes/terminal ainda não é completa.
- Multiagente configurável e memória por projeto ainda estão pendentes.
- Não há ainda recuperação de checkpoint depois de encerramento completo do processo.
