#!/usr/bin/env bash
set -euo pipefail

if (($# < 3)) || [[ "$2" != "--" ]]; then
  echo "usage: $0 <service> -- <command> [args...]" >&2
  exit 2
fi

service="$1"
shift 2

config="${DOM_CPU_AFFINITY_FILE:-/opt/dom/local-services/cpu-affinity.conf}"
cpus=""

if [[ -e "$config" ]]; then
  if [[ ! -r "$config" ]]; then
    echo "$0: cannot read $config" >&2
    exit 1
  fi
  cpus="$(awk -v service="$service" '
    {
      sub(/#.*/, "")
      if ($0 ~ /^[[:space:]]*$/) next
      eq = index($0, "=")
      if (eq == 0) next
      key = substr($0, 1, eq - 1)
      value = substr($0, eq + 1)
      gsub(/^[[:space:]]+|[[:space:]]+$/, "", key)
      gsub(/^[[:space:]]+|[[:space:]]+$/, "", value)
      if (key == service) {
        print value
        exit
      }
    }
  ' "$config")"
fi

if [[ -n "$cpus" ]]; then
  if ! command -v taskset >/dev/null 2>&1; then
    echo "$0: CPU affinity configured for $service but taskset is unavailable" >&2
    exit 1
  fi
  exec taskset -c "$cpus" "$@"
fi

exec "$@"
