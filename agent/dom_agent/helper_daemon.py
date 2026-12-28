"""Root-side socket service for signed capability execution.

On systems whose root filesystem is mounted ``nosuid`` (common on Android
userdata), an unprivileged Agent cannot use a setuid ``sudo`` to reach root.
This daemon is started directly by root and listens on a Unix socket. The
Agent (running as ``dom-agent``) sends the already-signed request over that
socket; the daemon verifies it with the same helper code and executes it as
root. No setuid transition and no PAM session are involved.
"""

from __future__ import annotations

import argparse
import json
import os
import pwd
import shutil
import socket
import socketserver
import stat
import struct
import sys
from pathlib import Path

from .helper import DEFAULT_CONFIG, KeyEditError, handle, load_config

DEFAULT_SOCKET = "/run/dom-helper.sock"


def _peer_uid(connection: socket.socket) -> int:
    raw = connection.getsockopt(
        socket.SOL_SOCKET, socket.SO_PEERCRED, struct.calcsize("3i")
    )
    return struct.unpack("3i", raw)[1]


class _RequestHandler(socketserver.BaseRequestHandler):
    def _write(self, response: dict) -> None:
        self.request.sendall(
            (json.dumps(response, ensure_ascii=False) + "\n").encode("utf-8")
        )

    def handle(self) -> None:
        try:
            uid = _peer_uid(self.request)
            allowed_uids = {0}
            try:
                allowed_uids.add(pwd.getpwnam("dom-agent").pw_uid)
            except KeyError:
                pass
            if uid not in allowed_uids:
                raise KeyEditError("unauthorized socket peer")

            raw = self.request.makefile("rb").read()
            if not raw.strip():
                raise KeyEditError("empty helper request")
            payload = json.loads(raw)
            if not isinstance(payload, dict):
                raise KeyEditError("helper request must be a JSON object")
            config = load_config(str(self.server.config_path))
            result = handle(payload, config)
            self._write({"ok": True, "result": result})
        except Exception as exc:  # noqa: BLE001 - all failures become JSON
            print(f"dom-helperd: {exc}", file=sys.stderr)
            try:
                self._write({"ok": False, "error": str(exc)})
            except OSError:
                pass


class _Server(socketserver.ThreadingUnixStreamServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(self, address: str, config_path: str):
        self.config_path = config_path
        super().__init__(address, _RequestHandler)


def _prepare_socket(path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists() or path.is_symlink():
        if not stat.S_ISSOCK(path.lstat().st_mode):
            raise SystemExit(f"refusing to replace non-socket path: {path}")
        path.unlink()


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="DOM root helper socket service")
    parser.add_argument("--config", default=DEFAULT_CONFIG)
    parser.add_argument("--socket", default=DEFAULT_SOCKET)
    args = parser.parse_args(argv)

    if os.geteuid() != 0:
        print("dom-helperd must run as root", file=sys.stderr)
        return 1

    socket_path = Path(args.socket)
    _prepare_socket(socket_path)
    server = _Server(str(socket_path), args.config)
    try:
        os.chmod(socket_path, 0o660)
        shutil.chown(socket_path, user="root", group="dom-agent")
        print(f"dom-helperd listening on {socket_path}", file=sys.stderr)
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
        try:
            socket_path.unlink()
        except FileNotFoundError:
            pass
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
