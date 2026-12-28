#!/usr/bin/env bash
set -euo pipefail

if [[ -f /opt/dom/dom.env ]]; then
  set -a
  # shellcheck disable=SC1091
  . /opt/dom/dom.env
  set +a
fi

exec env HOME=/opt/dom USER=dom LOGNAME=dom \
  setpriv --reuid=dom --regid=dom --clear-groups \
  /usr/bin/java -jar /opt/dom/dom-server.jar
