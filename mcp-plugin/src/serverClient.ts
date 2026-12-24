export interface DeviceView {
  id: string;
  name: string;
  platform: string | null;
  status: string;
  sshHost: string | null;
  sshPort: number;
  sshUser: string | null;
  lastHeartbeatAt: string | null;
}

export interface EffectiveCapabilityView {
  capabilityKey: string;
  version: string;
  source: string;
  queryMode: string;
  mutatesState: boolean;
  requiresSudo: boolean;
  manifest: Record<string, unknown>;
  parameterPolicy: Record<string, unknown> | null;
}

export interface CapabilityOperationView {
  id: string;
  requesterType: string;
  requesterId: string | null;
  deviceId: string;
  capabilityKey: string;
  capabilityVersion: string;
  params: Record<string, unknown>;
  purpose: string | null;
  status: string;
  approvalMode: string | null;
  consentId: string | null;
  decidedBy: string | null;
  decidedAt: string | null;
  decisionNote: string | null;
  result: Record<string, unknown> | null;
  error: string | null;
  finishedAt: string | null;
  expiresAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface CapabilityResourceView {
  id: string;
  resourceType: string;
  resourceKey: string;
  deviceId: string;
  capabilityKey: string;
  capabilityVersion: string;
  ownerType: string;
  ownerId: string | null;
  params: Record<string, unknown>;
  status: string;
  expiresAt: string | null;
  originOperationId: string | null;
  cleanupCapabilityKey: string;
  cleanupCapabilityVersion: string;
  cleanupAttempts: number;
  nextCleanupAt: string | null;
  revokeReason: string | null;
  createdAt: string;
  updatedAt: string;
  cleanedAt: string | null;
  revokedAt: string | null;
}

export class DomApiError extends Error {
  constructor(
    public readonly status: number,
    message: string,
  ) {
    super(`DOM API HTTP ${status}: ${message}`);
  }
}

export class DomServerClient {
  constructor(
    private readonly baseUrl: string,
    private readonly machineToken: string,
  ) {}

  private async request<T>(method: string, path: string, body?: unknown): Promise<T> {
    const headers: Record<string, string> = {
      Authorization: `Bearer ${this.machineToken}`,
      Accept: "application/json",
    };
    if (body !== undefined) {
      headers["Content-Type"] = "application/json";
    }
    let response: Response;
    try {
      response = await fetch(`${this.baseUrl}${path}`, {
        method,
        headers,
        body: body === undefined ? undefined : JSON.stringify(body),
        signal: AbortSignal.timeout(20_000),
      });
    } catch (error) {
      throw new Error(`cannot reach DOM server: ${error instanceof Error ? error.message : String(error)}`);
    }
    const text = await response.text();
    let parsed: unknown = {};
    if (text) {
      try {
        parsed = JSON.parse(text);
      } catch {
        throw new DomApiError(response.status, text.slice(0, 300));
      }
    }
    if (!response.ok) {
      const record = (parsed ?? {}) as Record<string, unknown>;
      const message =
        typeof record.message === "string"
          ? record.message
          : typeof record.error === "string"
            ? record.error
            : text.slice(0, 300);
      throw new DomApiError(response.status, message);
    }
    return parsed as T;
  }

  listDevices(): Promise<DeviceView[]> {
    return this.request<DeviceView[]>("GET", "/api/machine/devices");
  }

  listCapabilities(deviceId: string): Promise<EffectiveCapabilityView[]> {
    return this.request<EffectiveCapabilityView[]>(
      "GET",
      `/api/machine/devices/${encodeURIComponent(deviceId)}/capabilities`,
    );
  }

  listOperations(): Promise<CapabilityOperationView[]> {
    return this.request<CapabilityOperationView[]>("GET", "/api/machine/operations");
  }

  getOperation(id: string): Promise<CapabilityOperationView> {
    return this.request<CapabilityOperationView>(
      "GET",
      `/api/machine/operations/${encodeURIComponent(id)}`,
    );
  }

  createOperation(payload: {
    deviceId: string;
    capabilityKey: string;
    capabilityVersion: string;
    params: Record<string, unknown>;
    purpose?: string;
  }): Promise<CapabilityOperationView> {
    return this.request<CapabilityOperationView>("POST", "/api/machine/operations", payload);
  }

  listResources(): Promise<CapabilityResourceView[]> {
    return this.request<CapabilityResourceView[]>("GET", "/api/machine/resources");
  }

  getResource(id: string): Promise<CapabilityResourceView> {
    return this.request<CapabilityResourceView>(
      "GET",
      `/api/machine/resources/${encodeURIComponent(id)}`,
    );
  }

  revokeResource(id: string): Promise<CapabilityResourceView> {
    return this.request<CapabilityResourceView>(
      "POST",
      `/api/machine/resources/${encodeURIComponent(id)}/revoke`,
    );
  }
}
