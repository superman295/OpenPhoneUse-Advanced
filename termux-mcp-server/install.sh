#!/data/data/com.termux/files/usr/bin/sh
set -eu

echo "Installing OpenPhoneUse Termux MCP server"
pkg install -y python
mkdir -p "$HOME/openphoneuse-mcp"
cp termux_mcp_server.py "$HOME/openphoneuse-mcp/termux_mcp_server.py"
chmod 700 "$HOME/openphoneuse-mcp/termux_mcp_server.py"

# Generate the token without printing it to shell history.
python3 - <<'PY'
from termux_mcp_server import load_or_create_token
load_or_create_token()
print('token ready in ~/.openphoneuse-mcp-token')
PY

mkdir -p "$HOME/.termux/boot"
cat > "$HOME/.termux/boot/openphoneuse-mcp" <<'EOF'
#!/data/data/com.termux/files/usr/bin/sh
cd "$HOME/openphoneuse-mcp"
exec python3 termux_mcp_server.py --host 127.0.0.1 --port 8765 >> "$HOME/openphoneuse-mcp/server.log" 2>&1
EOF
chmod 700 "$HOME/.termux/boot/openphoneuse-mcp"

echo
echo "Installed. Start now with:"
echo "  python3 ~/openphoneuse-mcp/termux_mcp_server.py --host 127.0.0.1 --port 8765"
echo
echo "Then add this MCP server in OpenPhoneUse Advanced:"
echo "  URL: http://127.0.0.1:8765/mcp"
echo "  Token: contents of ~/.openphoneuse-mcp-token"
echo
echo "The server binds only to loopback and requires the bearer token."
