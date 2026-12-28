import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
export class LocalKeyStore {
    dataDir;
    keysDir;
    statePath;
    state = { requests: {} };
    constructor(dataDir) {
        this.dataDir = dataDir;
        this.keysDir = path.join(dataDir, "keys");
        this.statePath = path.join(dataDir, "state.json");
        fs.mkdirSync(this.keysDir, { recursive: true, mode: 0o700 });
        fs.chmodSync(this.keysDir, 0o700);
        this.load();
    }
    load() {
        try {
            const raw = fs.readFileSync(this.statePath, "utf8");
            const parsed = JSON.parse(raw);
            this.state = parsed && typeof parsed.requests === "object" ? parsed : { requests: {} };
        }
        catch {
            this.state = { requests: {} };
        }
    }
    save() {
        const temporary = `${this.statePath}.tmp-${process.pid}`;
        fs.writeFileSync(temporary, JSON.stringify(this.state, null, 2) + "\n", { mode: 0o600 });
        fs.renameSync(temporary, this.statePath);
        try {
            fs.chmodSync(this.statePath, 0o600);
        }
        catch {
            // Best-effort on filesystems without POSIX modes.
        }
    }
    generateKey(requestId) {
        const privateKeyPath = path.join(this.keysDir, requestId);
        if (fs.existsSync(privateKeyPath)) {
            throw new Error(`key file already exists for request ${requestId}`);
        }
        const result = spawnSync("ssh-keygen", ["-q", "-t", "ed25519", "-N", "", "-C", `dom-${requestId}`, "-f", privateKeyPath], { encoding: "utf8", stdio: ["ignore", "pipe", "pipe"] });
        if (result.error) {
            throw new Error(`cannot run ssh-keygen: ${result.error.message}`);
        }
        if (result.status !== 0) {
            throw new Error(`ssh-keygen failed: ${(result.stderr || result.stdout).trim()}`);
        }
        const privateMode = 0o600;
        try {
            fs.chmodSync(privateKeyPath, privateMode);
        }
        catch {
            // Best-effort.
        }
        const publicKey = fs.readFileSync(`${privateKeyPath}.pub`, "utf8").trim();
        try {
            fs.unlinkSync(`${privateKeyPath}.pub`);
        }
        catch {
            // The public key is also in the state file; removing the duplicate is optional.
        }
        return { privateKeyPath, publicKey };
    }
    addPending(entry) {
        this.state.requests[entry.requestId] = entry;
        this.save();
    }
    update(requestId, patch) {
        const entry = this.state.requests[requestId];
        if (!entry)
            return null;
        this.state.requests[requestId] = { ...entry, ...patch };
        this.save();
        return this.state.requests[requestId];
    }
    get(requestId) {
        return this.state.requests[requestId] ?? null;
    }
    list() {
        return Object.values(this.state.requests);
    }
    remove(requestId) {
        const entry = this.state.requests[requestId];
        if (entry) {
            this.deleteFile(entry.privateKeyPath);
            delete this.state.requests[requestId];
            this.save();
        }
    }
    sweepExpired(now = Date.now()) {
        let changed = false;
        for (const [requestId, entry] of Object.entries(this.state.requests)) {
            const terminal = entry.status === "rejected" ||
                entry.status === "expired" ||
                entry.status === "revoked" ||
                entry.status === "cleaned" ||
                entry.status === "failed" ||
                entry.status === "revoking" ||
                entry.status === "install_failed";
            const expired = (entry.expiresAt && Date.parse(entry.expiresAt) <= now) ||
                (entry.requestExpiresAt && Date.parse(entry.requestExpiresAt) <= now);
            if (terminal || expired) {
                this.deleteFile(entry.privateKeyPath);
                delete this.state.requests[requestId];
                changed = true;
            }
        }
        if (changed)
            this.save();
    }
    deleteFile(filePath) {
        try {
            fs.unlinkSync(filePath);
        }
        catch {
            // Already gone.
        }
    }
}
export function shellQuote(value) {
    return `'${value.replaceAll("'", "'\\''")}'`;
}
export function buildSshCommand(entry) {
    const host = entry.sshHost ?? "";
    const user = entry.sshUser ?? "";
    const port = entry.sshPort ?? 22;
    return [
        "ssh",
        "-i",
        shellQuote(entry.privateKeyPath),
        "-p",
        String(port),
        "-o",
        "IdentitiesOnly=yes",
        "-o",
        "StrictHostKeyChecking=accept-new",
        "-o",
        "BatchMode=yes",
        shellQuote(`${user}@${host}`),
    ].join(" ");
}
