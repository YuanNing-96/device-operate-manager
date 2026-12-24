"""Command-line entry point for dom-agent."""

from __future__ import annotations

import argparse
import asyncio
import json
import logging
import platform
import socket
import sys
from pathlib import Path
from typing import Any

from . import __version__
from .agent import run_agent
from .collectors import collect_os_info
from .config import load_config, save_config
from .http_client import HttpError, get_json, post_json


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="dom-agent", description="DOM Linux device agent")
    parser.add_argument("--version", action="version", version=f"dom-agent {__version__}")
    subparsers = parser.add_subparsers(dest="command", required=True)

    enroll = subparsers.add_parser("enroll", help="pair this device with a one-time code")
    enroll.add_argument("--server-url", required=True)
    enroll.add_argument("--pairing-code", required=True)
    enroll.add_argument("--config", default="./agent-config.json")
    enroll.add_argument("--name")
    enroll.add_argument("--ssh-host")
    enroll.add_argument("--ssh-port", type=int, default=22)
    enroll.add_argument("--data-dir")
    enroll.add_argument("--helper-path", default="/usr/local/libexec/dom-helper")
    enroll.add_argument("--capability-backend", choices=["helper", "sandbox"], default="helper")
    enroll.add_argument("--bwrap-path", default="/usr/bin/bwrap")
    enroll.add_argument("--capability-readonly-sandbox", choices=["required", "off"], default="required")
    enroll.add_argument("--ca-file")
    enroll.add_argument("--heartbeat-seconds", type=float, default=10)
    enroll.add_argument("--inventory-seconds", type=float, default=300)
    enroll.add_argument("--force", action="store_true")

    run = subparsers.add_parser("run", help="run the agent")
    run.add_argument("--config", default="./agent-config.json")
    run.add_argument("--verbose", action="store_true")

    args = parser.parse_args(argv)
    if args.command == "enroll":
        return enroll_device(args)
    if args.command == "run":
        return run_device(args)
    return 2


def enroll_device(args: argparse.Namespace) -> int:
    config_path = Path(args.config).expanduser().resolve()
    if config_path.exists() and not args.force:
        print(f"config already exists: {config_path} (use --force to overwrite)", file=sys.stderr)
        return 2
    data_dir = Path(args.data_dir).expanduser().resolve() if args.data_dir else config_path.parent / "agent-data"
    request = {
        "pairingCode": args.pairing_code,
        "name": args.name or socket.gethostname(),
        "platform": platform.system().lower() or "linux",
        "hostname": socket.gethostname(),
        "sshHost": args.ssh_host,
        "sshPort": args.ssh_port,
        "agentVersion": __version__,
        "osInfo": collect_os_info(),
    }
    try:
        response = post_json(
            args.server_url.rstrip("/") + "/api/agent/enroll",
            request,
            ca_file=args.ca_file,
        )
    except HttpError as exc:
        print(f"enrollment failed: {exc}", file=sys.stderr)
        return 1
    signing_public_key = None
    signing_key_id = None
    try:
        signing = get_json(
            args.server_url.rstrip("/") + "/api/signing/public-key",
            ca_file=args.ca_file,
        )
        signing_public_key = signing.get("publicKey")
        signing_key_id = signing.get("keyId")
    except HttpError as exc:
        print(f"warning: could not fetch signing public key: {exc}", file=sys.stderr)
    config = {
        "server_url": args.server_url.rstrip("/"),
        "device_id": response["deviceId"],
        "device_token": response["deviceToken"],
        "protocol_version": response.get("protocolVersion", 1),
        "name": request["name"],
        "ssh_host": args.ssh_host,
        "ssh_port": args.ssh_port,
        "helper_path": args.helper_path,
        "capability_backend": args.capability_backend,
        "bwrap_path": args.bwrap_path,
        "capability_readonly_sandbox": args.capability_readonly_sandbox,
        "data_dir": str(data_dir),
        "heartbeat_seconds": args.heartbeat_seconds,
        "inventory_seconds": args.inventory_seconds,
        "ca_file": args.ca_file,
        "agent_version": __version__,
        "signing_public_key": signing_public_key,
        "signing_key_id": signing_key_id,
    }
    save_config(config_path, config)
    print(f"enrolled device {response['deviceId']}; config written to {config_path}")
    return 0


def run_device(args: argparse.Namespace) -> int:
    logging.basicConfig(
        level=logging.DEBUG if args.verbose else logging.INFO,
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
        stream=sys.stderr,
    )
    config = load_config(args.config)
    try:
        asyncio.run(run_agent(config))
    except KeyboardInterrupt:
        return 130
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
