#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PYTHON="${PYTHON:-python3}"
VERSION="${1:-$(sed -n 's/^version = "\(.*\)"/\1/p' "$ROOT/agent/pyproject.toml" | head -1)}"
OUT="$ROOT/out"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

mkdir -p "$OUT" "$TMP/wheels"
"$PYTHON" -m pip wheel --no-deps --no-build-isolation --wheel-dir "$TMP/wheels" "$ROOT/agent" >/dev/null
WHEEL="$(find "$TMP/wheels" -maxdepth 1 -name 'dom_agent-*.whl' | head -1)"
[[ -n "$WHEEL" ]] || { echo "no agent wheel was built" >&2; exit 1; }
WHEEL_NAME="$(basename "$WHEEL")"
WHEEL_SHA="$(sha256sum "$WHEEL" | awk '{print $1}')"

"$PYTHON" - "$TMP/manifest.json" "$VERSION" "$WHEEL_NAME" "$WHEEL_SHA" <<'PY'
import json
import sys

path, version, wheel, wheel_sha = sys.argv[1:]
with open(path, "w", encoding="utf-8") as handle:
    json.dump(
        {"version": version, "wheel": wheel, "wheel_sha256": wheel_sha},
        handle,
        ensure_ascii=False,
        indent=2,
    )
    handle.write("\n")
PY

cp "$WHEEL" "$TMP/$WHEEL_NAME"
tar -C "$TMP" -czf "$OUT/dom-agent-update-$VERSION.tar.gz" manifest.json "$WHEEL_NAME"
sha256sum "$OUT/dom-agent-update-$VERSION.tar.gz"
