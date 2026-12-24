import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { getDefaultEnvironment, StdioClientTransport } from "@modelcontextprotocol/sdk/client/stdio.js";
import fs from "node:fs";

const apiUrl = process.env.DOM_SERVER_URL || "http://127.0.0.1:8080";
const adminToken = process.env.DOM_ADMIN_TOKEN;
const dshToken = process.env.DOM_DSH_TOKEN;
if (!adminToken || !dshToken) {
  throw new Error("DOM_ADMIN_TOKEN and DOM_DSH_TOKEN are required for the smoke test");
}

function decode(result) {
  const first = result?.content?.[0];
  if (!first || first.type !== "text") throw new Error("tool returned no text content");
  if (result.isError) throw new Error(`tool error: ${first.text}`);
  try {
    return JSON.parse(first.text);
  } catch {
    return first.text;
  }
}

async function approve(operationId) {
  const response = await fetch(`${apiUrl}/api/operations/${operationId}/approve`, {
    method: "POST",
    headers: { Authorization: `Bearer ${adminToken}`, "Content-Type": "application/json" },
    body: JSON.stringify({ mode: "single", note: "smoke" }),
  });
  if (!response.ok) throw new Error(`approve failed: ${response.status} ${await response.text()}`);
  return response.json();
}

async function getOperation(operationId) {
  const response = await fetch(`${apiUrl}/api/operations/${operationId}`, {
    headers: { Authorization: `Bearer ${adminToken}` },
  });
  if (!response.ok) throw new Error(`get operation failed: ${response.status}`);
  return response.json();
}

const transport = new StdioClientTransport({
  command: "node",
  args: ["dist/index.js"],
  cwd: process.cwd(),
  env: {
    ...getDefaultEnvironment(),
    DOM_SERVER_URL: apiUrl,
    DOM_DSH_TOKEN: dshToken,
    DOM_PLUGIN_DATA_DIR: process.env.DOM_PLUGIN_DATA_DIR || "../.agent/plugin-data",
  },
});
const client = new Client({ name: "dom-smoke", version: "0.3.0" });
await client.connect(transport);

const deviceResult = decode(await client.callTool({ name: "dom_list_devices", arguments: {} }));
console.log("devices:", JSON.stringify(deviceResult));
const device = deviceResult.find((item) => item.status === "online") || deviceResult[0];
if (!device) throw new Error("no device available");
const sshUser = device.sshAllowedUsers?.[0];
if (!sshUser) {
  throw new Error("device has no SSH user allowed by the local whitelist and server policy");
}

const requested = decode(
  await client.callTool({
    name: "dom_request_access",
    arguments: {
      device: device.name,
      ssh_user: sshUser,
      purpose: "插件冒烟测试",
      ttl_seconds: 120,
    },
  }),
);
console.log("request:", JSON.stringify(requested));
await new Promise((resolve) => setTimeout(resolve, 300));
const approved = await approve(requested.request_id);
console.log("approved:", approved.status, approved.approvalMode);

const waited = decode(
  await client.callTool({
    name: "dom_wait_for_access",
    arguments: { request_id: requested.request_id, timeout_seconds: 30 },
  }),
);
console.log("active:", JSON.stringify(waited));
if (!waited.private_key_path || !fs.existsSync(waited.private_key_path)) {
  throw new Error("private key file was not created");
}
console.log("private key mode:", (fs.statSync(waited.private_key_path).mode & 0o777).toString(8));
const keys = decode(await client.callTool({ name: "dom_list_keys", arguments: {} }));
console.log("keys:", JSON.stringify(keys));
const revoked = decode(
  await client.callTool({
    name: "dom_revoke_access",
    arguments: { request_id: requested.request_id },
  }),
);
console.log("revoked:", JSON.stringify(revoked));
await new Promise((resolve) => setTimeout(resolve, 2000));
const finalView = await getOperation(requested.request_id);
console.log("final operation status:", finalView.status);
console.log("local private key exists after revoke:", fs.existsSync(waited.private_key_path));
await client.close();
