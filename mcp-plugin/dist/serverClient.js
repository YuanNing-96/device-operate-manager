export class DomApiError extends Error {
    status;
    constructor(status, message) {
        super(`DOM API HTTP ${status}: ${message}`);
        this.status = status;
    }
}
export class DomServerClient {
    baseUrl;
    machineToken;
    constructor(baseUrl, machineToken) {
        this.baseUrl = baseUrl;
        this.machineToken = machineToken;
    }
    async request(method, path, body) {
        const headers = {
            Authorization: `Bearer ${this.machineToken}`,
            Accept: "application/json",
        };
        if (body !== undefined) {
            headers["Content-Type"] = "application/json";
        }
        let response;
        try {
            response = await fetch(`${this.baseUrl}${path}`, {
                method,
                headers,
                body: body === undefined ? undefined : JSON.stringify(body),
                signal: AbortSignal.timeout(20_000),
            });
        }
        catch (error) {
            throw new Error(`cannot reach DOM server: ${error instanceof Error ? error.message : String(error)}`);
        }
        const text = await response.text();
        let parsed = {};
        if (text) {
            try {
                parsed = JSON.parse(text);
            }
            catch {
                throw new DomApiError(response.status, text.slice(0, 300));
            }
        }
        if (!response.ok) {
            const record = (parsed ?? {});
            const message = typeof record.message === "string"
                ? record.message
                : typeof record.error === "string"
                    ? record.error
                    : text.slice(0, 300);
            throw new DomApiError(response.status, message);
        }
        return parsed;
    }
    listDevices() {
        return this.request("GET", "/api/machine/devices");
    }
    listCapabilities(deviceId) {
        return this.request("GET", `/api/machine/devices/${encodeURIComponent(deviceId)}/capabilities`);
    }
    listOperations() {
        return this.request("GET", "/api/machine/operations");
    }
    getOperation(id) {
        return this.request("GET", `/api/machine/operations/${encodeURIComponent(id)}`);
    }
    createOperation(payload) {
        return this.request("POST", "/api/machine/operations", payload);
    }
    listResources() {
        return this.request("GET", "/api/machine/resources");
    }
    getResource(id) {
        return this.request("GET", `/api/machine/resources/${encodeURIComponent(id)}`);
    }
    revokeResource(id) {
        return this.request("POST", `/api/machine/resources/${encodeURIComponent(id)}/revoke`);
    }
}
