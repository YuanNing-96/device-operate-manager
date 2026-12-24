#!/usr/bin/env bash
set -euo pipefail

if [[ "$(id -u)" -ne 0 ]]; then
  echo "run this script as root" >&2
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
AGENT_SRC="$REPO_DIR/agent"

command -v python3 >/dev/null || { echo "python3 is required" >&2; exit 1; }
command -v sudo >/dev/null || echo "WARNING: sudo not found; dom-helper cannot be invoked until sudo is installed"
command -v bwrap >/dev/null || echo "WARNING: bwrap not found; read-only capabilities cannot run until bubblewrap is installed"

if ! id -u dom-agent >/dev/null 2>&1; then
  useradd --system --home-dir /var/lib/dom-agent --shell /usr/sbin/nologin dom-agent
fi

install -d -o dom-agent -g dom-agent /var/lib/dom-agent
install -d /opt/dom-agent /etc/dom-agent /usr/local/libexec

if [[ ! -x /opt/dom-agent/venv/bin/python ]]; then
  python3 -m venv /opt/dom-agent/venv
fi
/opt/dom-agent/venv/bin/pip install --no-cache-dir --disable-pip-version-check --upgrade pip >/dev/null
/opt/dom-agent/venv/bin/pip install --no-cache-dir "$AGENT_SRC"

cat > /usr/local/libexec/dom-helper <<'EOF'
#!/bin/sh
exec /opt/dom-agent/venv/bin/dom-helper "$@"
EOF
chmod 0755 /usr/local/libexec/dom-helper

if [[ ! -f /etc/dom-agent/helper.json ]]; then
  install -m 0644 "$SCRIPT_DIR/helper.json.example" /etc/dom-agent/helper.json
  echo "Created /etc/dom-agent/helper.json; edit allowed_ssh_users before enabling the service."
fi
chown root:root /etc/dom-agent/helper.json
chmod 0644 /etc/dom-agent/helper.json

install -m 0440 "$SCRIPT_DIR/dom-agent.sudoers" /etc/sudoers.d/dom-agent
install -m 0644 "$SCRIPT_DIR/dom-agent.service" /etc/systemd/system/dom-agent.service

systemctl daemon-reload
systemctl enable dom-agent.service

cat <<EOF
Agent installed. Next:
1. Edit /etc/dom-agent/helper.json and add the SSH login user(s) you allow.
2. Create a one-time pairing code in the DOM Web UI.
3. Enroll as the agent user (config will be owned by dom-agent):
     runuser -u dom-agent -- /opt/dom-agent/venv/bin/dom-agent enroll \
       --server-url https://<dom-host> \
       --pairing-code <CODE> \
       --name "<device name>" \
       --ssh-user <allowed SSH user> \
        --ssh-host <LAN address> \
        --config /var/lib/dom-agent/config.json \
        --data-dir /var/lib/dom-agent
4. As root, copy the device trust information into the helper config:
     "$SCRIPT_DIR/configure-helper-trust.sh" \
       /var/lib/dom-agent/config.json /etc/dom-agent/helper.json
5. systemctl start dom-agent.service
EOF
