#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
RELEASE="${1:-$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["version"])' "$ROOT/package.json")}"
JAVA_HOME="${JAVA_HOME:-$ROOT/.tools/jdk}"
PYTHON="${PYTHON:-$ROOT/.venv/bin/python}"
NPM="${NPM:-npm}"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

if [[ ! -x "$JAVA_HOME/bin/java" ]]; then
  echo "JAVA_HOME is not a usable JDK: $JAVA_HOME" >&2
  exit 1
fi
if [[ ! -x "$PYTHON" ]]; then
  PYTHON="$(command -v python3)"
fi

echo "building server..."
(cd "$ROOT/server" && JAVA_HOME="$JAVA_HOME" ./mvnw -q -DskipTests package)
echo "building web..."
(cd "$ROOT/web" && "$NPM" run build >/dev/null)
echo "building DSH plugin..."
(cd "$ROOT/mcp-plugin" && "$NPM" run build >/dev/null)
echo "building agent wheel..."
mkdir -p "$TMP/wheels"
"$PYTHON" -m pip wheel --no-deps --no-build-isolation --wheel-dir "$TMP/wheels" \
  "$ROOT/agent" >/dev/null

STAGE="$ROOT/out/dom-install-$RELEASE"
rm -rf "$STAGE" "$ROOT/out/dom-install-$RELEASE.tar.gz"
mkdir -p "$STAGE"/{server/web,server/deploy,agent/deploy/agent,dsh-plugin/mcp-plugin,android,docs}

cp "$ROOT/README.md" "$ROOT/INSTALL.md" "$ROOT/LICENSE" "$STAGE/"
cp "$ROOT/server/target/dom-server-0.0.1-SNAPSHOT.jar" "$STAGE/server/dom-server.jar"
cp -R "$ROOT/web/dist/." "$STAGE/server/web/"
cp -R "$ROOT/deploy/compose.yaml" "$ROOT/deploy/nginx" "$ROOT/deploy/scripts" \
  "$ROOT/deploy/supervisor" "$ROOT/deploy/README.md" "$ROOT/deploy/.env.example" \
  "$STAGE/server/deploy/"
install -m 0644 "$ROOT/deploy/agent/dom-agent.service" "$STAGE/server/deploy/dom-agent.service"

cp -R "$ROOT/agent/dom_agent" "$ROOT/agent/pyproject.toml" "$ROOT/agent/README.md" \
  "$STAGE/agent/"
cp -R "$ROOT/deploy/agent/." "$STAGE/agent/deploy/agent/"
mkdir -p "$STAGE/agent/wheels"
cp "$TMP/wheels"/*.whl "$STAGE/agent/wheels/"

cp "$ROOT/package.json" "$ROOT/cordis.patch.yml" "$ROOT/README.md" "$ROOT/LICENSE" \
  "$STAGE/dsh-plugin/"
cp "$ROOT/mcp-plugin/package.json" "$ROOT/mcp-plugin/package-lock.json" \
  "$ROOT/mcp-plugin/README.md" "$STAGE/dsh-plugin/mcp-plugin/"
cp -R "$ROOT/mcp-plugin/dist" "$STAGE/dsh-plugin/mcp-plugin/"

touch "$STAGE/android/.gitkeep"
cp -R "$ROOT/docs/." "$STAGE/docs/"

"$PYTHON" - "$ROOT" "$STAGE" "$RELEASE" <<'PY'
import datetime
import json
import subprocess
import sys
from pathlib import Path

root, stage, release = (Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3])


def json_version(path: Path) -> str:
    return json.loads(path.read_text(encoding="utf-8"))["version"]


def pyproject_version(path: Path) -> str:
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("version = "):
            return line.split("=", 1)[1].strip().strip('"')
    return "unknown"


commit = subprocess.run(
    ["git", "-C", str(root), "rev-parse", "--short", "HEAD"],
    capture_output=True, text=True, check=False,
).stdout.strip()
working_tree = subprocess.run(
    ["git", "-C", str(root), "status", "--porcelain"],
    capture_output=True, text=True, check=False,
).stdout.strip()
manifest = {
    "release": release,
    "generated_at": datetime.datetime.now(datetime.timezone.utc)
    .replace(microsecond=0)
    .isoformat()
    .replace("+00:00", "Z"),
    "source_commit": commit,
    "working_tree": "dirty" if working_tree else "clean",
    "modules": {
        "server": {"version": "0.0.1-SNAPSHOT", "entry": "server/dom-server.jar"},
        "web": {"version": json_version(root / "web/package.json"), "entry": "server/web/index.html"},
        "agent": {
            "version": pyproject_version(root / "agent/pyproject.toml"),
            "install": "agent/deploy/agent/install.sh",
        },
        "dsh_plugin": {
            "version": json_version(root / "mcp-plugin/package.json"),
            "entry": "dsh-plugin/package.json",
        },
        "android": {"version": "not-included"},
    },
}
(stage / "manifest.json").write_text(
    json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
    encoding="utf-8",
)
PY

(cd "$STAGE" && find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS)
(cd "$ROOT/out" && tar -czf "dom-install-$RELEASE.tar.gz" "dom-install-$RELEASE")
echo "built $ROOT/out/dom-install-$RELEASE.tar.gz"
sha256sum "$ROOT/out/dom-install-$RELEASE.tar.gz"
