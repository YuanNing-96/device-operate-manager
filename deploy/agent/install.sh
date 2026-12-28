#!/usr/bin/env bash
set -euo pipefail

if [[ "$(id -u)" -ne 0 ]]; then
  echo "run this script as root" >&2
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
AGENT_SRC="$REPO_DIR/agent"
if [[ ! -f "$AGENT_SRC/pyproject.toml" && -f "$REPO_DIR/pyproject.toml" ]]; then
  # Complete install package layout: agent/ is the module root.
  AGENT_SRC="$REPO_DIR"
fi
if [[ ! -f "$AGENT_SRC/pyproject.toml" ]]; then
  echo "cannot find agent source (pyproject.toml) under $REPO_DIR" >&2
  exit 1
fi

command -v python3 >/dev/null || { echo "python3 is required" >&2; exit 1; }
command -v sudo >/dev/null || echo "WARNING: sudo not found; dom-helper cannot be invoked until sudo is installed"
command -v bwrap >/dev/null || echo "WARNING: bwrap not found; read-only capabilities cannot run until bubblewrap is installed"

HAS_SYSTEMD=false
if command -v systemctl >/dev/null 2>&1 && [[ -d /run/systemd/system ]]; then
  HAS_SYSTEMD=true
fi

if ! id -u dom-agent >/dev/null 2>&1; then
  NOLOGIN_SHELL="$(command -v nologin || true)"
  [[ -n "$NOLOGIN_SHELL" ]] || NOLOGIN_SHELL=/bin/false
  useradd --system --home-dir /var/lib/dom-agent --shell "$NOLOGIN_SHELL" dom-agent
fi

install -d -o dom-agent -g dom-agent /var/lib/dom-agent
install -d -m 0750 /var/lib/dom-helper
install -d /opt/dom-agent /etc/dom-agent /usr/local/libexec

if [[ ! -x /opt/dom-agent/venv/bin/python ]]; then
  python3 -m venv /opt/dom-agent/venv
fi
/opt/dom-agent/venv/bin/pip install --no-cache-dir --disable-pip-version-check --upgrade pip >/dev/null
WHEEL=""
for candidate in "$REPO_DIR/agent/wheels"/*.whl "$REPO_DIR/wheels"/*.whl; do
  if [[ -f "$candidate" ]]; then
    WHEEL="$candidate"
    break
  fi
done
if [[ -n "$WHEEL" ]]; then
  /opt/dom-agent/venv/bin/pip install --no-cache-dir --force-reinstall "$WHEEL"
else
  /opt/dom-agent/venv/bin/pip install --no-cache-dir --force-reinstall "$AGENT_SRC"
fi

cat > /usr/local/libexec/dom-helper <<'EOF'
#!/bin/sh
exec /opt/dom-agent/venv/bin/dom-helper "$@"
EOF
chmod 0755 /usr/local/libexec/dom-helper

if [[ ! -f /etc/dom-agent/helper.json ]]; then
  install -m 0644 "$SCRIPT_DIR/helper.json.example" /etc/dom-agent/helper.json
  echo "Created /etc/dom-agent/helper.json."
fi
chown root:root /etc/dom-agent/helper.json
chmod 0644 /etc/dom-agent/helper.json

SSH_USERS_FILE=/etc/dom-agent/ssh-users.json
if [[ ! -f "$SSH_USERS_FILE" ]]; then
  install -m 0640 -o root -g dom-agent /dev/null "$SSH_USERS_FILE"
  printf '{\n  "allowed_ssh_users": []\n}\n' > "$SSH_USERS_FILE"
  echo "Created $SSH_USERS_FILE; edit it to add allowed SSH users."
fi
chown root:dom-agent "$SSH_USERS_FILE"
chmod 0640 "$SSH_USERS_FILE"

install -m 0440 "$SCRIPT_DIR/dom-agent.sudoers" /etc/sudoers.d/dom-agent
install -m 0755 "$SCRIPT_DIR/start-agent.sh" /opt/dom-agent/start-agent.sh
install -m 0755 "$SCRIPT_DIR/stop-agent.sh" /opt/dom-agent/stop-agent.sh
install -m 0755 "$SCRIPT_DIR/status-agent.sh" /opt/dom-agent/status-agent.sh
install -m 0755 "$SCRIPT_DIR/dom-agent-updater" /usr/local/libexec/dom-agent-updater

if $HAS_SYSTEMD; then
  install -m 0644 "$SCRIPT_DIR/dom-agent.service" /etc/systemd/system/dom-agent.service
  systemctl daemon-reload
  systemctl enable dom-agent.service
else
  echo "systemctl not found; skipping systemd unit installation."
fi

if $HAS_SYSTEMD; then
  START_COMMAND="systemctl start dom-agent.service"
else
  START_COMMAND="/opt/dom-agent/start-agent.sh"
fi

cat <<EOF
Agent installed. Next:
1. Edit /etc/dom-agent/ssh-users.json and add the SSH login user(s) you allow.
2. Create a one-time pairing code in the DOM Web UI.
3. Enroll as the agent user (config will be owned by dom-agent):
     setpriv --reuid=dom-agent --regid=dom-agent --clear-groups \
       env HOME=/var/lib/dom-agent \
       /opt/dom-agent/venv/bin/dom-agent enroll \
       --server-url https://<dom-host> \
       --pairing-code <CODE> \
       --name "<device name>" \
       --ssh-host <LAN address> \
       --config /var/lib/dom-agent/config.json \
        --data-dir /var/lib/dom-agent
4. As root, copy the device trust information into the helper config:
     "$SCRIPT_DIR/configure-helper-trust.sh" \
       /var/lib/dom-agent/config.json /etc/dom-agent/helper.json
5. Start the agent:
     $START_COMMAND
EOF
