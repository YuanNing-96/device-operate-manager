import os from "node:os";
import path from "node:path";

export interface PluginConfig {
  serverUrl: string;
  machineToken: string;
  dataDir: string;
  protocolVersion: number;
}

function expandHome(value: string): string {
  if (value === "~") return os.homedir();
  if (value.startsWith("~/")) return path.join(os.homedir(), value.slice(2));
  return value;
}

export function loadConfig(): PluginConfig {
  const serverUrl = process.env.DOM_SERVER_URL?.trim();
  const machineToken = process.env.DOM_MACHINE_TOKEN?.trim();
  if (!serverUrl) {
    throw new Error("DOM_SERVER_URL is required");
  }
  if (!machineToken) {
    throw new Error("DOM_MACHINE_TOKEN is required");
  }
  const dataDir = expandHome(
    process.env.DOM_PLUGIN_DATA_DIR?.trim() || "~/.local/share/dom-dsh-plugin",
  );
  return {
    serverUrl: serverUrl.replace(/\/+$/, ""),
    machineToken,
    dataDir,
    protocolVersion: Number(process.env.DOM_PROTOCOL_VERSION || 1),
  };
}
