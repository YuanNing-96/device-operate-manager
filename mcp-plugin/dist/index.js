import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { randomUUID } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { z } from "zod";
import { loadConfig } from "./config.js";
import { buildSshCommand, LocalKeyStore } from "./keyStore.js";
import { DomApiError, DomServerClient, } from "./serverClient.js";
const VERSION = "0.4.0";
const OPERATION_TERMINAL = new Set(["succeeded", "failed", "rejected", "expired", "cancelled"]);
const ACCESS_CAPABILITY = "authorized_keys.set";
const SSH_USERS_CAPABILITY = "ssh.users.list";
function textResult(value, isError = false) {
    return {
        content: [
            {
                type: "text",
                text: typeof value === "string" ? value : JSON.stringify(value, null, 2),
            },
        ],
        ...(isError ? { isError: true } : {}),
    };
}
function errorMessage(error) {
    if (error instanceof DomApiError)
        return error.message;
    if (error instanceof Error)
        return error.message;
    return String(error);
}
async function resolveDevice(server, query) {
    const devices = await server.listDevices();
    const device = devices.find((item) => item.id === query) ??
        devices.find((item) => item.name === query) ??
        devices.find((item) => item.name.toLowerCase() === query.toLowerCase());
    if (!device) {
        throw new Error(`找不到设备 '${query}'。可用设备：${devices
            .map((item) => `${item.name} (${item.status})`)
            .join("、")}`);
    }
    return device;
}
async function main() {
    const config = loadConfig();
    const server = new DomServerClient(config.serverUrl, config.dshToken);
    const keyStore = new LocalKeyStore(config.dataDir);
    keyStore.sweepExpired();
    const reconcileTimer = setInterval(() => {
        void reconcileLocalKeys(server, keyStore);
    }, 30_000);
    reconcileTimer.unref();
    const mcp = new McpServer({ name: "dom-dsh-plugin", version: VERSION });
    mcp.registerTool("dom_list_devices", {
        description: "列出 DOM 管理的设备，供选择 SSH 目标。",
        inputSchema: {},
    }, async () => {
        try {
            return textResult(await server.listDevices());
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    mcp.registerTool("dom_list_capabilities", {
        description: "列出某台设备当前生效的能力包（含版本、输入/输出 schema、读写与 sudo 信息、参数策略）。",
        inputSchema: {
            device: z.string().min(1).describe("设备名称或设备 ID（先调 dom_list_devices）"),
        },
    }, async (args) => {
        try {
            const device = await resolveDevice(server, args.device);
            const capabilities = await server.listCapabilities(device.id);
            return textResult({ device, capabilities });
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    mcp.registerTool("dom_list_ssh_users", {
        description: "查询某台设备本机可 SSH 登录的用户。通过独立的 ssh.users.list 只读能力操作单执行，受现有审批同意机制管理；服务端会先套用设备级结果黑名单，再返回过滤后的结果。",
        inputSchema: {
            device: z.string().min(1).describe("设备名称或设备 ID（先调 dom_list_devices）"),
            timeout_seconds: z
                .number()
                .int()
                .min(1)
                .max(600)
                .optional()
                .describe("操作已入队时等待结果的秒数，默认 30；仍待审批时立即返回 pending"),
        },
    }, async (args) => {
        try {
            const device = await resolveDevice(server, args.device);
            const capabilities = await server.listCapabilities(device.id);
            const capability = capabilities.find((item) => item.capabilityKey === SSH_USERS_CAPABILITY);
            if (!capability) {
                return textResult(`设备 ${device.name} 当前没有生效的 ${SSH_USERS_CAPABILITY} 能力；请先在 DOM Web 的“能力授权”中允许该能力。`, true);
            }
            let view = await server.createOperation({
                deviceId: device.id,
                capabilityKey: capability.capabilityKey,
                capabilityVersion: capability.version,
                params: {},
                purpose: "DSH 查询设备 SSH 登录用户",
            });
            if (view.status !== "pending" && !OPERATION_TERMINAL.has(view.status)) {
                const deadline = Date.now() + (args.timeout_seconds ?? 30) * 1000;
                while (!OPERATION_TERMINAL.has(view.status) && Date.now() < deadline) {
                    await new Promise((resolve) => setTimeout(resolve, 1000));
                    view = await server.getOperation(view.id);
                }
            }
            const result = view.result;
            const users = result && Array.isArray(result.users) ? result.users : [];
            const nextStep = view.status === "pending"
                ? "请审批人在 DOM Web 的“能力操作”页批准；批准后用 dom_wait_for_operation 等待结果。"
                : OPERATION_TERMINAL.has(view.status)
                    ? view.status === "succeeded"
                        ? "查询完成，result.users 是服务端过滤后的 SSH 用户。"
                        : "操作未成功，请查看 error 或操作单详情。"
                    : "操作已入队，用 dom_wait_for_operation 等待结果。";
            return textResult({
                device: { id: device.id, name: device.name, status: device.status },
                capability_key: capability.capabilityKey,
                capability_version: capability.version,
                operation_id: view.id,
                status: view.status,
                approval_mode: view.approvalMode,
                warnings: view.warnings ?? [],
                users,
                result,
                next_step: nextStep,
            });
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    mcp.registerTool("dom_request_operation", {
        description: "向 DOM 发起一次能力操作（操作单）。只创建请求，不批准自己；有匹配同意时可能直接入队，否则等待人工在 Web 批准。",
        inputSchema: {
            device: z.string().min(1).describe("设备名称或设备 ID"),
            capability_key: z.string().min(1).max(64).describe("能力 key，例如 service.status"),
            capability_version: z
                .string()
                .min(1)
                .max(64)
                .optional()
                .describe("能力版本；省略则使用该设备当前生效的版本"),
            params: z
                .record(z.string(), z.unknown())
                .default({})
                .describe("能力输入参数，必须符合能力包 inputSchema 与服务端参数策略"),
            purpose: z.string().min(1).max(255).describe("用途，会展示给审批人"),
        },
    }, async (args) => {
        try {
            const device = await resolveDevice(server, args.device);
            const capabilities = await server.listCapabilities(device.id);
            const capability = capabilities.find((item) => item.capabilityKey === args.capability_key &&
                (args.capability_version === undefined || item.version === args.capability_version));
            if (!capability) {
                const available = capabilities
                    .map((item) => `${item.capabilityKey}@${item.version}`)
                    .join("、");
                return textResult(`设备 ${device.name} 当前没有能力 ${args.capability_key}${args.capability_version ? `@${args.capability_version}` : ""}。可用：${available || "（无）"}`, true);
            }
            const created = await server.createOperation({
                deviceId: device.id,
                capabilityKey: capability.capabilityKey,
                capabilityVersion: capability.version,
                params: args.params,
                purpose: args.purpose,
            });
            return textResult({
                ...created,
                device: { id: device.id, name: device.name, status: device.status },
                next_step: created.status === "pending"
                    ? "等待审批人在 DOM Web 批准；批准后用 dom_wait_for_operation 等待结果。"
                    : "已入队执行；用 dom_wait_for_operation 等待结果。",
            });
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    mcp.registerTool("dom_wait_for_operation", {
        description: "等待一次能力操作单进入终态（成功/失败/拒绝），返回结果。",
        inputSchema: {
            operation_id: z.string().min(1),
            timeout_seconds: z.number().int().min(1).max(600).optional(),
        },
    }, async (args) => {
        const timeoutMs = (args.timeout_seconds ?? 120) * 1000;
        const deadline = Date.now() + timeoutMs;
        try {
            let view = await server.getOperation(args.operation_id);
            while (!OPERATION_TERMINAL.has(view.status)) {
                if (Date.now() >= deadline) {
                    return textResult({
                        ...view,
                        message: "仍在等待审批或执行；可再次调用 dom_wait_for_operation。",
                    });
                }
                await new Promise((resolve) => setTimeout(resolve, 1000));
                view = await server.getOperation(args.operation_id);
            }
            return textResult(view);
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    mcp.registerTool("dom_get_operation", {
        description: "查询一次能力操作单的状态与结果（不等待）。",
        inputSchema: { operation_id: z.string().min(1) },
    }, async (args) => {
        try {
            return textResult(await server.getOperation(args.operation_id));
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    mcp.registerTool("dom_list_operations", {
        description: "列出当前 DSH 令牌发起的能力操作单。",
        inputSchema: {},
    }, async () => {
        try {
            return textResult(await server.listOperations());
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    mcp.registerTool("dom_request_access", {
        description: "向 DOM 申请一台设备的临时 SSH 密钥。使用通用 authorized_keys.set 能力操作单，只生成请求；需人工在 Web/客户端批准，本工具不会批准自己。",
        inputSchema: {
            device: z.string().min(1).describe("设备名称或设备 ID（先调 dom_list_devices）"),
            ssh_user: z
                .string()
                .min(1)
                .max(64)
                .describe("本次要登录的 SSH 用户，先通过 dom_list_ssh_users 获取可用名单（可能需审批）"),
            purpose: z.string().min(1).max(255).describe("用途，会展示给审批人"),
            ttl_seconds: z
                .number()
                .int()
                .min(60)
                .max(28800)
                .optional()
                .describe("申请的有效期（秒）；省略则使用服务端默认值"),
        },
    }, async (args) => {
        try {
            const device = await resolveDevice(server, args.device);
            const capabilities = await server.listCapabilities(device.id);
            const capability = capabilities.find((item) => item.capabilityKey === ACCESS_CAPABILITY);
            if (!capability) {
                return textResult(`设备 ${device.name} 当前没有生效的 ${ACCESS_CAPABILITY} 能力；请先在 DOM Web 的“能力授权”中为设备所在组允许该能力。`, true);
            }
            const ttlSeconds = args.ttl_seconds ?? 3600;
            const keyId = randomUUID();
            const generated = keyStore.generateKey(keyId);
            const expiresAt = new Date(Date.now() + ttlSeconds * 1000).toISOString();
            try {
                const created = await server.createOperation({
                    deviceId: device.id,
                    capabilityKey: capability.capabilityKey,
                    capabilityVersion: capability.version,
                    params: {
                        ssh_user: args.ssh_user,
                        key_id: keyId,
                        public_key: generated.publicKey,
                        expires_at: expiresAt,
                    },
                    purpose: args.purpose,
                });
                const target = pathWithRequestId(generated.privateKeyPath, created.id);
                fsRename(generated.privateKeyPath, target);
                keyStore.addPending({
                    requestId: created.id,
                    deviceId: device.id,
                    deviceName: device.name,
                    purpose: args.purpose,
                    ttlSeconds,
                    publicKey: generated.publicKey,
                    privateKeyPath: target,
                    status: created.status,
                    createdAt: created.createdAt,
                    keyId,
                    expiresAt,
                    sshHost: device.sshHost,
                    sshPort: device.sshPort,
                    sshUser: args.ssh_user,
                });
                return textResult({
                    request_id: created.id,
                    operation_id: created.id,
                    status: created.status,
                    device: { id: device.id, name: device.name, status: device.status },
                    capability_key: capability.capabilityKey,
                    capability_version: capability.version,
                    purpose: args.purpose,
                    key_id: keyId,
                    ttl_seconds: ttlSeconds,
                    expires_at: expiresAt,
                    warnings: created.warnings ?? [],
                    next_step: created.status === "pending"
                        ? "请审批人在 DOM Web 的“能力操作”页批准，然后用 dom_wait_for_access 等待结果。"
                        : "操作单已入队，用 dom_wait_for_access 等待结果。",
                });
            }
            catch (error) {
                fsUnlink(generated.privateKeyPath);
                throw error;
            }
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    mcp.registerTool("dom_wait_for_access", {
        description: "等待 DOM 审批和 Agent 安装公钥；批准后返回 SSH 命令和本地私钥路径。",
        inputSchema: {
            request_id: z.string().min(1),
            timeout_seconds: z.number().int().min(1).max(600).optional(),
        },
    }, async (args) => {
        const entry = keyStore.get(args.request_id);
        if (!entry) {
            return textResult("本地没有这个请求的密钥记录；可能已清理，或请求不是本插件发起的。", true);
        }
        const timeoutMs = (args.timeout_seconds ?? 120) * 1000;
        const deadline = Date.now() + timeoutMs;
        try {
            while (true) {
                const result = await refreshAccess(server, keyStore, entry);
                if (result.terminal)
                    return textResult(result.payload, result.isError);
                if (Date.now() >= deadline) {
                    return textResult({
                        request_id: args.request_id,
                        status: result.status,
                        message: "仍在等待人工审批或 Agent 安装；可再次调用 dom_wait_for_access。",
                    });
                }
                await new Promise((resolve) => setTimeout(resolve, 1000));
            }
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    mcp.registerTool("dom_get_access", {
        description: "查询一次请求状态（不等待）。",
        inputSchema: { request_id: z.string().min(1) },
    }, async (args) => {
        const entry = keyStore.get(args.request_id);
        if (!entry)
            return textResult("本地没有这个请求的密钥记录。", true);
        try {
            const result = await refreshAccess(server, keyStore, entry);
            return textResult(result.payload, result.isError);
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    mcp.registerTool("dom_revoke_access", {
        description: "主动吊销一次申请对应的 SSH 密钥，并清理本地私钥。",
        inputSchema: { request_id: z.string().min(1) },
    }, async (args) => {
        const entry = keyStore.get(args.request_id);
        if (!entry)
            return textResult("本地没有这个请求的密钥记录。", true);
        try {
            let resource = await findResource(server, keyStore, entry);
            if (!resource) {
                const operation = await server.getOperation(entry.requestId);
                if (operation.status === "succeeded") {
                    resource = await findResource(server, keyStore, entry);
                }
                if (!resource) {
                    keyStore.remove(args.request_id);
                    return textResult({
                        request_id: args.request_id,
                        status: operation.status,
                        message: operation.status === "pending" || operation.status === "queued"
                            ? "操作单尚未生效，已删除本地私钥；未执行的操作单请审批人拒绝。"
                            : "操作单没有产生可撤销的资源，已删除本地私钥。",
                    });
                }
            }
            if (["active", "cleanup_queued", "cleanup_failed"].includes(resource.status)) {
                const revoked = await server.revokeResource(resource.id);
                keyStore.remove(args.request_id);
                return textResult({
                    request_id: args.request_id,
                    resource_id: resource.id,
                    key_id: resource.resourceKey,
                    status: revoked.status,
                    message: "已请求撤销并清理本地私钥。",
                });
            }
            keyStore.remove(args.request_id);
            return textResult({
                request_id: args.request_id,
                resource_id: resource.id,
                key_id: resource.resourceKey,
                status: resource.status,
                message: "资源已不在生效状态，已删除本地私钥。",
            });
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    mcp.registerTool("dom_list_keys", {
        description: "列出当前 DSH 令牌名下的授权密钥资源（M3 通用资源记录）。",
        inputSchema: {},
    }, async () => {
        try {
            const resources = await server.listResources();
            return textResult(resources.filter((item) => item.resourceType === "authorized_key"));
        }
        catch (error) {
            return textResult(errorMessage(error), true);
        }
    });
    const transport = new StdioServerTransport();
    await mcp.connect(transport);
    console.error(`dom-dsh-plugin ${VERSION} ready; server=${config.serverUrl} dataDir=${config.dataDir}`);
}
async function findResource(server, keyStore, entry) {
    if (entry.resourceId) {
        try {
            return await server.getResource(entry.resourceId);
        }
        catch (error) {
            if (!(error instanceof DomApiError && error.status === 404))
                throw error;
        }
    }
    const resources = await server.listResources();
    const found = resources.find((item) => item.originOperationId === entry.requestId) ??
        (entry.keyId
            ? resources.find((item) => item.resourceType === "authorized_key" && item.resourceKey === entry.keyId)
            : undefined);
    if (!found)
        return null;
    keyStore.update(entry.requestId, {
        resourceId: found.id,
        keyId: found.resourceKey,
        expiresAt: found.expiresAt,
        status: found.status,
    });
    return found;
}
async function refreshAccess(server, keyStore, entry) {
    if (entry.expiresAt && Date.parse(entry.expiresAt) <= Date.now()) {
        keyStore.remove(entry.requestId);
        return {
            terminal: true,
            isError: false,
            status: "expired",
            payload: {
                request_id: entry.requestId,
                status: "expired",
                message: "本地有效期已过，已删除本地私钥。",
            },
        };
    }
    const operation = await server.getOperation(entry.requestId);
    keyStore.update(entry.requestId, {
        status: operation.status,
        expiresAt: entry.expiresAt,
    });
    if (operation.status === "succeeded") {
        const resource = await findResource(server, keyStore, entry);
        if (!resource) {
            return {
                terminal: false,
                isError: false,
                status: operation.status,
                payload: {
                    request_id: operation.id,
                    status: "succeeded",
                    message: "公钥已写入，正在等待服务端登记资源。",
                },
            };
        }
        const updated = keyStore.update(entry.requestId, {
            status: resource.status,
            resourceId: resource.id,
            keyId: resource.resourceKey,
            expiresAt: resource.expiresAt,
        });
        if (resource.status === "active" && updated) {
            if (resource.expiresAt && Date.parse(resource.expiresAt) <= Date.now()) {
                keyStore.remove(entry.requestId);
                return {
                    terminal: true,
                    isError: false,
                    status: "expired",
                    payload: {
                        request_id: operation.id,
                        status: "expired",
                        message: "资源已到期，已删除本地私钥。",
                    },
                };
            }
            return {
                terminal: true,
                isError: false,
                status: "active",
                payload: {
                    request_id: operation.id,
                    operation_id: operation.id,
                    resource_id: resource.id,
                    status: "active",
                    key_id: resource.resourceKey,
                    device: {
                        id: entry.deviceId,
                        name: entry.deviceName,
                        host: entry.sshHost,
                        port: entry.sshPort,
                        ssh_user: entry.sshUser,
                    },
                    expires_at: resource.expiresAt,
                    private_key_path: updated.privateKeyPath,
                    ssh_command: buildSshCommand(updated),
                    message: "公钥已安装；可以直接使用 ssh_command。用完请调用 dom_revoke_access。",
                },
            };
        }
        keyStore.remove(entry.requestId);
        const failedCleanup = resource.status === "cleanup_failed";
        return {
            terminal: true,
            isError: failedCleanup,
            status: resource.status,
            payload: {
                request_id: operation.id,
                resource_id: resource.id,
                status: resource.status,
                message: failedCleanup
                    ? "资源清理失败，服务端会重试；本地私钥已删除。"
                    : "资源已失效或正在清理，本地私钥已删除。",
            },
        };
    }
    if (["failed", "rejected", "cancelled", "expired"].includes(operation.status)) {
        keyStore.remove(entry.requestId);
        return {
            terminal: true,
            isError: operation.status === "failed",
            status: operation.status,
            payload: {
                request_id: operation.id,
                status: operation.status,
                message: operation.status === "failed"
                    ? operation.error || "操作单执行失败；本地私钥已清理。"
                    : "操作单未生效；本地私钥已清理。",
            },
        };
    }
    return {
        terminal: false,
        isError: false,
        status: operation.status,
        payload: { request_id: operation.id, status: operation.status },
    };
}
async function reconcileLocalKeys(server, keyStore) {
    for (const entry of keyStore.list()) {
        try {
            await refreshAccess(server, keyStore, entry);
        }
        catch {
            // The server may be temporarily unreachable; the next tick or tool call retries.
        }
    }
}
function pathWithRequestId(oldPath, requestId) {
    return path.join(path.dirname(oldPath), requestId);
}
function fsRename(from, to) {
    fs.renameSync(from, to);
}
function fsUnlink(target) {
    try {
        fs.unlinkSync(target);
    }
    catch {
        // Already gone.
    }
}
main().catch((error) => {
    console.error(error instanceof Error ? error.stack ?? error.message : String(error));
    process.exit(1);
});
