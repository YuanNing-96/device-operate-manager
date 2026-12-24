#!/usr/bin/env bash
set -euo pipefail

DOMAIN="${1:-dom.local}"
IP="${2:-127.0.0.1}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT="${DOM_TLS_DIR:-$SCRIPT_DIR/../secrets/tls}"

mkdir -p "$OUT"
chmod 700 "$OUT"

if [[ ! -f "$OUT/ca.key" ]]; then
  openssl genrsa -out "$OUT/ca.key" 4096
  openssl req -x509 -new -nodes -key "$OUT/ca.key" -sha256 -days 3650 \
    -subj "/CN=DOM Local CA" -out "$OUT/ca.crt"
fi

openssl genrsa -out "$OUT/server.key" 2048
openssl req -new -key "$OUT/server.key" -subj "/CN=$DOMAIN" -out "$OUT/server.csr"

cat > "$OUT/server.ext" <<EOF
basicConstraints=CA:FALSE
keyUsage=digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=@alt_names
[alt_names]
DNS.1=$DOMAIN
DNS.2=localhost
IP.1=$IP
IP.2=127.0.0.1
EOF

openssl x509 -req -in "$OUT/server.csr" -CA "$OUT/ca.crt" -CAkey "$OUT/ca.key" \
  -CAcreateserial -out "$OUT/server.crt" -days 825 -sha256 -extfile "$OUT/server.ext"

chmod 600 "$OUT/ca.key" "$OUT/server.key"
rm -f "$OUT/server.csr" "$OUT/server.ext"

echo "TLS material written to $OUT"
echo "Trust $OUT/ca.crt on browsers/phones; server: $DOMAIN ($IP)"
