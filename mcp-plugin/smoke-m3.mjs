import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { getDefaultEnvironment, StdioClientTransport } from "@modelcontextprotocol/sdk/client/stdio.js";

const apiUrl = process.env.DOM_SERVER_URL || "http://127.0.0.1:8080";
const adminToken = process.env.DOM_ADMIN_TOKEN;
const machineToken = process.env.DOM_MACHINE_TOKEN;
const deviceName = process.env.DOM_M3_DEVICE;
if (!adminToken || !machineToken || !deviceName) {
  throw new Error("DOM_ADMIN_TOKEN, DOM_MACHINE_TOKEN and DOM_M3_DEVICE are required");
}
const capabilityKey = process.env.DOM_M3_CAPABILITY || "service.status";
const params = JSON.parse(process.env.DOM_M3_PARAMS || '{"services":["sshd"]}');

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

const transport = new StdioClientTransport({
  command: "node",
  args: ["dist/index.js"],
  cwd: process.cwd(),
  env: {
    ...getDefaultEnvironment(),
    DOM_SERVER_URL: apiUrl,
    DOM_MACHINE_TOKEN: machineToken,
    DOM_PLUGIN_DATA_DIR: process.env.DOM_PLUGIN_DATA_DIR || "/tmp/dom-m3-plugin-data",
  },
});
const client = new Client({ name: "dom-m3-smoke", version: "0.1.0" });
await client.connect(transport);

const capabilityResult = decode(
  await client.callTool({ name: "dom_list_capabilities", arguments: { device: deviceName } }),
);
console.log(
  "capabilities:",
  (capabilityResult.capabilities || [])
    .map((item) => `${item.capabilityKey}@${item.version}`)
    .join(", "),
);
if (!(capabilityResult.capabilities || []).some((item) => item.capabilityKey === capabilityKey)) {
  throw new Error(`capability ${capabilityKey} is not effective for ${deviceName}`);
}

const requested = decode(
  await client.callTool({
    name: "dom_request_operation",
    arguments: {
      device: deviceName,
      capability_key: capabilityKey,
      params,
      purpose: "M3 插件冒烟测试",
    },
  }),
);
console.log("operation:", requested.id, requested.status, requested.approvalMode);

if (requested.status === "pending") {
  const response = await fetch(`${apiUrl}/api/operations/${requested.id}/approve`, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${adminToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ mode: "single", note: "smoke-m3" }),
  });
  if (!response.ok) throw new Error(`approve failed: ${response.status} ${await response.text()}`);
  console.log("approved:", (await response.json()).status);
} else if (requested.status !== "queued") {
  throw new Error(`unexpected operation status: ${requested.status}`);
}

const waited = decode(
  await client.callTool({
    name: "dom_wait_for_operation",
    arguments: { operation_id: requested.id, timeout_seconds: 30 },
  }),
);
console.log("final:", waited.status, waited.error ?? "ok");
if (waited.status !== "succeeded") throw new Error(`operation failed: ${waited.error}`);

const fetched = decode(
  await client.callTool({
    name: "dom_get_operation",
    arguments: { operation_id: requested.id },
  }),
);
if (fetched.id !== requested.id) throw new Error("dom_get_operation returned a different operation");

const listed = decode(await client.callTool({ name: "dom_list_operations", arguments: {} }));
if (!Array.isArray(listed) || !listed.some((item) => item.id === requested.id)) {
  throw new Error("dom_list_operations does not include the created operation");
}
console.log("plugin M3 smoke ok; operations:", listed.length);
await client.close();
