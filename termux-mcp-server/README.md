# OpenPhoneUse Termux MCP Server

Servidor MCP local, autenticado e complementar ao OpenPhoneUse Advanced. Ele roda dentro do Termux e expõe ferramentas reais de terminal, arquivos, busca, Git e análise de projetos para o cliente MCP do aplicativo.

## Segurança

- Escuta apenas em `127.0.0.1` por padrão.
- Exige `Authorization: Bearer <token>`.
- O token fica em `~/.openphoneuse-mcp-token` com permissão `0600`.
- Não use `--host 0.0.0.0`; isso exporia o servidor à rede local.
- Ferramentas de arquivo ficam confinadas ao diretório `--root` configurado.
- `termux_exec` é propositalmente poderoso; o aplicativo cliente classifica a ferramenta como potencialmente destrutiva e pede confirmação conforme a política de risco.

## Instalação no Termux

Copie esta pasta para o Termux e execute:

```sh
cd termux-mcp-server
sh install.sh
```

Inicie agora:

```sh
python3 ~/openphoneuse-mcp/termux_mcp_server.py --host 127.0.0.1 --port 8765
```

Ou, se o Termux:Boot estiver instalado, o instalador já cria `~/.termux/boot/openphoneuse-mcp` para iniciar após boot/unlock.

## Configuração no OpenPhoneUse Advanced

1. Abra Conectores.
2. Adicione o servidor MCP:

   `http://127.0.0.1:8765/mcp`

3. Abra Manage no servidor e cole o token:

   ```sh
   cat ~/.openphoneuse-mcp-token
   ```

4. Use Test. O resultado esperado informa 7 ferramentas.

## Ferramentas expostas

- `termux_exec`: executa comandos shell com cwd, stdin e timeout, retornando stdout/stderr/exit code.
- `read_file`: lê arquivos texto com números de linha.
- `write_file`: escreve/anexa arquivos texto, com backup `.bak` opcional.
- `list_dir`: lista diretórios.
- `search_content`: busca texto ou regex recursivamente.
- `git`: status, diff, log e commit em repositórios.
- `project_info`: resume linguagens, extensões e manifests de dependências.

## Teste manual

```sh
TOKEN=$(cat ~/.openphoneuse-mcp-token)
curl -s -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"test","version":"1"}}}' \
  http://127.0.0.1:8765/mcp
```

## Limitações reais

- O transporte implementado é Streamable HTTP POST com resposta JSON. O cliente Android também aceita respostas SSE, mas este servidor local não depende de SSE.
- STDIO MCP direto não é usado porque aplicativos Android não podem simplesmente executar processos de outro app com stdin/stdout como um desktop sem violar o isolamento do Android. A ponte HTTP loopback autenticada é a alternativa funcional sem root.
- Comandos que permanecem em execução após timeout podem deixar processos filhos destacados; o Android não oferece controle total de grupos de processos entre aplicativos sem root.
