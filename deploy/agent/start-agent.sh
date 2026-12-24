#!/usr/bin/env bash
set -euo pipefail

if [[ "$(id -u)" -ne 0 ]]; then
  echo "run as root" >&2
  exit 1
fi

AGENT_HOME=/var/lib/dom-agent
PID_FILE="$AGENT_HOME/agent.pid"
LOG_FILE="$AGENT_HOME/agent.log"
CONFIG="$AGENT_HOME/config.json"
BIN="/opt/dom-agent/venv/bin/dom-agent"
HELPER_HOME=/var/lib/dom-helper
HELPERD="/opt/dom-agent/venv/bin/dom-helperd"
HELPER_CONFIG=/etc/dom-agent/helper.json
HELPER_PID="$HELPER_HOME/helperd.pid"
HELPER_LOG="$HELPER_HOME/helperd.log"
HELPER_SOCKET=/run/dom-helper.sock

if [[ ! -x "$BIN" ]]; then
  echo "missing $BIN; run deploy/agent/install.sh first" >&2
  exit 1
fi
if [[ ! -r "$CONFIG" ]]; then
  echo "missing $CONFIG; enroll the agent first" >&2
  exit 1
fi

install -d -o dom-agent -g dom-agent -m 0750 "$AGENT_HOME"
install -d -m 0750 "$HELPER_HOME"

echo "starting dom-helperd..."
helper_pid="$(cat "$HELPER_PID" 2>/dev/null || true)"
if [[ ! "$helper_pid" =~ ^[0-9]+$ ]] || ! kill -0 "$helper_pid" 2>/dev/null; then
  rm -f "$HELPER_PID" "$HELPER_SOCKET"
  if [[ ! -x "$HELPERD" ]]; then
    echo "missing $HELPERD; run deploy/agent/install.sh first" >&2
    exit 1
  fi
  nohup "$HELPERD" --config "$HELPER_CONFIG" --socket "$HELPER_SOCKET" \
    >> "$HELPER_LOG" 2>&1 &
  helper_pid=$!
  echo "$helper_pid" > "$HELPER_PID"
  for _ in $(seq 1 20); do
    [[ -S "$HELPER_SOCKET" ]] && break
    if ! kill -0 "$helper_pid" 2>/dev/null; then
      echo "dom-helperd exited during startup; see $HELPER_LOG" >&2
      rm -f "$HELPER_PID"
      tail -40 "$HELPER_LOG" >&2 || true
      exit 1
    fi
    sleep 0.25
  done
  if [[ ! -S "$HELPER_SOCKET" ]]; then
    echo "dom-helperd did not create $HELPER_SOCKET" >&2
    exit 1
  fi
fi

if [[ -f "$PID_FILE" ]]; then
  pid="$(cat "$PID_FILE" 2>/dev/null || true)"
  if [[ "$pid" =~ ^[0-9]+$ ]] && kill -0 "$pid" 2>/dev/null; then
    echo "dom-agent already running (pid $pid)"
    if [[ -r "/proc/$pid/environ" ]] && \
      ! tr '\0' '\n' < "/proc/$pid/environ" | grep -q '^DOM_HELPER_SOCKET='; then
      echo "warning: running dom-agent was started without DOM_HELPER_SOCKET;" >&2
      echo "         stop and start it again to use dom-helperd." >&2
    fi
    exit 0
  fi
fi
rm -f "$PID_FILE"

# setpriv avoids the runuser/PAM session-keyring issue seen in some Android
# chroots. chroot --userspec is a fallback for systems without setpriv.
if command -v setpriv >/dev/null 2>&1; then
  LAUNCH=(setpriv --reuid=dom-agent --regid=dom-agent --clear-groups)
elif command -v chroot >/dev/null 2>&1; then
  LAUNCH=(chroot --userspec=dom-agent:dom-agent /)
else
  echo "setpriv or chroot is required" >&2
  exit 1
fi

echo "starting dom-agent..."
nohup env HOME="$AGENT_HOME" PYTHONUNBUFFERED=1 \
  DOM_HELPER_SOCKET="$HELPER_SOCKET" "${LAUNCH[@]}" \
  "$BIN" run --config "$CONFIG" >> "$LOG_FILE" 2>&1 &
pid=$!
echo "$pid" > "$PID_FILE"

sleep 1
if ! kill -0 "$pid" 2>/dev/null; then
  echo "dom-agent exited during startup; see $LOG_FILE" >&2
  rm -f "$PID_FILE"
  tail -40 "$LOG_FILE" >&2 || true
  exit 1
fi
echo "dom-agent started (pid $pid)"
