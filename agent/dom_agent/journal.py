"""Small durable command journal: makes command retries return the first result."""

from __future__ import annotations

import json
import os
import tempfile
import time
from pathlib import Path
from typing import Any


class Journal:
    def __init__(self, path: str | Path, keep: int = 300):
        self.path = Path(path)
        self.keep = keep
        self.entries: dict[str, dict[str, Any]] = {}
        self._load()

    def _load(self) -> None:
        try:
            data = json.loads(self.path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            self.entries = {}
            return
        entries = data.get("entries") if isinstance(data, dict) else None
        self.entries = entries if isinstance(entries, dict) else {}

    def _save(self) -> None:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        entries = dict(self.entries)
        if len(entries) > self.keep:
            ordered = sorted(entries.items(), key=lambda item: item[1].get("updated_at", 0))
            entries = dict(ordered[-self.keep :])
            self.entries = entries
        fd, temp_name = tempfile.mkstemp(prefix=".dom-journal-", dir=str(self.path.parent))
        temp_path = Path(temp_name)
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as handle:
                json.dump({"entries": entries}, handle, ensure_ascii=False)
                handle.flush()
                os.fsync(handle.fileno())
            os.chmod(temp_path, 0o600)
            os.replace(temp_path, self.path)
        except Exception:
            try:
                temp_path.unlink()
            except FileNotFoundError:
                pass
            raise

    def get_completed(self, command_id: str) -> dict[str, Any] | None:
        entry = self.entries.get(command_id)
        if entry and entry.get("state") == "done":
            result = entry.get("result")
            return result if isinstance(result, dict) else None
        return None

    def start(self, command_id: str, action: str) -> None:
        self.entries[command_id] = {"state": "started", "action": action, "updated_at": time.time()}
        self._save()

    def finish(self, command_id: str, result: dict[str, Any]) -> None:
        entry = self.entries.get(command_id) or {}
        entry.update({"state": "done", "result": result, "updated_at": time.time()})
        self.entries[command_id] = entry
        self._save()
