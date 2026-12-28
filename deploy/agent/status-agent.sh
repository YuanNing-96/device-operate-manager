#!/usr/bin/env bash
set -euo pipefail

PID_FILE=/var/lib/dom-agent/agent.pid
pid="$(cat "$PID_FILE" 2>/dev/null || true)"
if [[ "$pid" =~ ^[0-9]+$ ]] && kill -0 "$pid" 2>/dev/null; then
  echo "dom-agent: running (pid $pid)"
else
  echo "dom-agent: stopped"
fi

HELPER_PID=/var/lib/dom-helper/helperd.pid
helper_pid="$(cat "$HELPER_PID" 2>/dev/null || true)"
if [[ "$helper_pid" =~ ^[0-9]+$ ]] && kill -0 "$helper_pid" 2>/dev/null; then
  echo "dom-helperd: running (pid $helper_pid)"
else
  echo "dom-helperd: stopped"
fi
