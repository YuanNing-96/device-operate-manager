#!/usr/bin/env bash
set -euo pipefail

if [[ "$(id -u)" -ne 0 ]]; then
  echo "run as root" >&2
  exit 1
fi

PID_FILE=/var/lib/dom-agent/agent.pid
HELPER_PID=/var/lib/dom-helper/helperd.pid
pid="$(cat "$PID_FILE" 2>/dev/null || true)"
if [[ ! "$pid" =~ ^[0-9]+$ ]] || ! kill -0 "$pid" 2>/dev/null; then
  echo "dom-agent is not running"
  rm -f "$PID_FILE"
else
  echo "stopping dom-agent (pid $pid)..."
  kill "$pid"
  for _ in $(seq 1 20); do
    if ! kill -0 "$pid" 2>/dev/null; then
      rm -f "$PID_FILE"
      echo "dom-agent stopped"
      break
    fi
    sleep 0.5
  done
  if kill -0 "$pid" 2>/dev/null; then
    echo "dom-agent did not stop within 10 seconds" >&2
    exit 1
  fi
fi

helper_pid="$(cat "$HELPER_PID" 2>/dev/null || true)"
if [[ "$helper_pid" =~ ^[0-9]+$ ]] && kill -0 "$helper_pid" 2>/dev/null; then
  echo "stopping dom-helperd (pid $helper_pid)..."
  kill "$helper_pid"
  for _ in $(seq 1 20); do
    if ! kill -0 "$helper_pid" 2>/dev/null; then
      break
    fi
    sleep 0.5
  done
  if kill -0 "$helper_pid" 2>/dev/null; then
    echo "dom-helperd did not stop within 10 seconds" >&2
    exit 1
  fi
fi
rm -f "$HELPER_PID" /run/dom-helper.sock
echo "stopped"
