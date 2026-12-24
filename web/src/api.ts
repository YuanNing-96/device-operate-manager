export interface AuthStatus {
  setupRequired: boolean
}

export interface User {
  id: string
  username: string
}

export interface Metric {
  collectedAt: string
  cpuPercent: number | null
  memPercent: number | null
  diskPercent: number | null
  uptimeSeconds: number | null
  gpu: GpuInfo | null
  services: Record<string, { active?: boolean; unit?: string; method?: string }> | null
}

export interface GpuInfo {
  available?: boolean
  nvidia?: Array<Record<string, unknown>>
  amd?: Array<Record<string, unknown>>
}

export interface Device {
  id: string
  name: string
  platform: string | null
  hostname: string | null
  sshHost: string | null
  sshPort: number
  status: string
  lastHeartbeatAt: string | null
  lastIp: string | null
  agentVersion: string | null
  createdAt: string
  osInfo: Record<string, unknown> | null
  hardware: Record<string, any> | null
  software: Record<string, any> | null
  latestMetrics: Metric | null
}

export interface DshToken {
  id: string
  name: string
  tokenPrefix: string
  scopes: string
  status: string
  createdAt: string
  lastUsedAt: string | null
  revokedAt: string | null
}

export interface CreatedDshToken {
  token: string
  identity: DshToken
}

export interface PairingCode {
  code: string
  expiresAt: string
  label: string
}

export interface AuditEntry {
  id: number
  actorType: string
  actorId: string | null
  action: string
  targetType: string | null
  targetId: string | null
  details: Record<string, unknown> | null
  ip: string | null
  occurredAt: string
}

export interface CapabilityPackageFile {
  path: string
  sha512: string
  size: number
  executable: boolean
}

export interface CapabilityVersion {
  id: string
  version: string
  source: string
  queryMode: string
  mutatesState: boolean
  requiresSudo: boolean
  manifest: Record<string, unknown>
  files: CapabilityPackageFile[]
  packageSha512: string | null
  signature: string | null
  signingKeyId: string | null
  status: string
  publishedAt: string | null
  createdAt: string
}

export interface Capability {
  key: string
  name: string
  summary: string | null
  versions: CapabilityVersion[]
}

export interface CapabilityPolicy {
  capabilityKey: string
  effect: string
  parameterPolicy: Record<string, unknown> | null
  updatedAt: string
}

export interface DeviceGroup {
  id: string
  name: string
  description: string | null
  deviceIds: string[]
  capabilities: CapabilityPolicy[]
  createdAt: string
  updatedAt: string
}

export interface EffectiveCapability {
  capabilityKey: string
  version: string
  source: string
  queryMode: string
  mutatesState: boolean
  requiresSudo: boolean
  manifest: Record<string, unknown>
  parameterPolicy: Record<string, unknown> | null
}

export interface DeviceCapabilitySource {
  sourceType: 'group' | 'device'
  sourceId: string | null
  sourceName: string | null
  effect: string
}

export interface DeviceCapabilityResultOption {
  value: string
  label: string
  selectable: boolean
  selected: boolean
  detail: Record<string, unknown>
}

export interface DeviceCapabilityLatestResult {
  operationId: string
  finishedAt: string | null
  result: Record<string, unknown>
}

export interface DeviceCapability {
  capabilityKey: string
  name: string
  summary: string | null
  version: string
  origin: string
  queryMode: string
  mutatesState: boolean
  requiresSudo: boolean
  manifest: Record<string, unknown>
  effective: boolean
  sources: DeviceCapabilitySource[]
  resultKind: 'direct' | 'configurable'
  resultConfig: { type: string; mode: string; label: string } | null
  config: Record<string, unknown> | null
  options: DeviceCapabilityResultOption[]
  latestResult: DeviceCapabilityLatestResult | null
  dshResult: Record<string, unknown> | null
}

export interface CapabilityOperation {
  id: string
  requesterType: string
  requesterId: string | null
  deviceId: string
  capabilityKey: string
  capabilityVersion: string
  params: Record<string, unknown>
  purpose: string | null
  status: string
  approvalMode: string | null
  consentId: string | null
  decidedBy: string | null
  decidedAt: string | null
  decisionNote: string | null
  result: Record<string, unknown> | null
  error: string | null
  finishedAt: string | null
  expiresAt: string | null
  createdAt: string
  updatedAt: string
  warnings: string[]
}

export interface CapabilityConsent {
  id: string
  subjectType: string
  subjectId: string
  deviceId: string
  capabilityKey: string
  capabilityVersion: string
  params: Record<string, unknown>
  mode: string
  expiresAt: string | null
  status: string
  createdBy: string | null
  createdAt: string
  revokedBy: string | null
  revokedAt: string | null
  note: string | null
}

export interface CapabilityResource {
  id: string
  resourceType: string
  resourceKey: string
  deviceId: string
  capabilityKey: string
  capabilityVersion: string
  ownerType: string
  ownerId: string | null
  params: Record<string, unknown>
  status: string
  expiresAt: string | null
  originOperationId: string | null
  cleanupCapabilityKey: string
  cleanupCapabilityVersion: string
  cleanupAttempts: number
  nextCleanupAt: string | null
  revokeReason: string | null
  createdAt: string
  updatedAt: string
  cleanedAt: string | null
  revokedAt: string | null
}

export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

const TOKEN_KEY = 'dom.token'

export function getToken(): string | null {
  return localStorage.getItem(TOKEN_KEY)
}

export function setToken(token: string): void {
  localStorage.setItem(TOKEN_KEY, token)
}

export function clearToken(): void {
  localStorage.removeItem(TOKEN_KEY)
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' }
  const token = getToken()
  if (token) headers.Authorization = `Bearer ${token}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  let response: Response
  try {
    response = await fetch(path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch (error) {
    throw new ApiError(0, `无法连接服务端：${error instanceof Error ? error.message : String(error)}`)
  }
  const text = await response.text()
  let data: unknown = null
  if (text) {
    try {
      data = JSON.parse(text)
    } catch {
      data = text
    }
  }
  if (response.status === 401) {
    clearToken()
    window.dispatchEvent(new Event('dom:unauthorized'))
  }
  if (!response.ok) {
    const record = (data ?? {}) as Record<string, unknown>
    const message =
      typeof record.message === 'string'
        ? record.message
        : typeof record.error === 'string'
          ? record.error
          : `请求失败（${response.status}）`
    throw new ApiError(response.status, message)
  }
  return data as T
}

export const api = {
  authStatus: () => request<AuthStatus>('GET', '/api/auth/status'),
  setup: (setupToken: string, username: string, password: string) =>
    request<{ token: string; user: User }>('POST', '/api/auth/setup', { setupToken, username, password }),
  login: (username: string, password: string) =>
    request<{ token: string; user: User }>('POST', '/api/auth/login', { username, password, clientType: 'web' }),
  me: () => request<User>('GET', '/api/auth/me'),
  logout: () => request<void>('POST', '/api/auth/logout'),
  listDevices: () => request<Device[]>('GET', '/api/devices'),
  updateDevice: (id: string, patch: Partial<Pick<Device, 'name' | 'sshHost' | 'sshPort'>>) =>
    request<Device>('PATCH', `/api/devices/${id}`, patch),
  listDeviceCapabilities: (id: string) =>
    request<DeviceCapability[]>('GET', `/api/devices/${id}/capabilities`),
  setDeviceCapabilityResultConfig: (
    id: string,
    capabilityKey: string,
    capabilityVersion: string,
    selected: string[],
  ) =>
    request<{ capabilityKey: string; capabilityVersion: string; config: Record<string, unknown> }>(
      'PUT',
      `/api/devices/${id}/capabilities/${encodeURIComponent(capabilityKey)}/result-config`,
      { capabilityVersion, config: { selected } },
    ),
  listDshTokens: () => request<DshToken[]>('GET', '/api/dsh-tokens'),
  createDshToken: (name: string) =>
    request<CreatedDshToken>('POST', '/api/dsh-tokens', { name }),
  revokeDshToken: (id: string) => request<void>('POST', `/api/dsh-tokens/${id}/revoke`),
  createPairingCode: (label: string) => request<PairingCode>('POST', '/api/pairing-codes', { label }),
  listAudit: (limit = 100) => request<AuditEntry[]>('GET', `/api/audit?limit=${limit}`),
  listCapabilities: () => request<Capability[]>('GET', '/api/capabilities'),
  listGroups: () => request<DeviceGroup[]>('GET', '/api/device-groups'),
  createGroup: (name: string, description: string) =>
    request<DeviceGroup>('POST', '/api/device-groups', { name, description }),
  addGroupMember: (groupId: string, deviceId: string) =>
    request<DeviceGroup>('POST', `/api/device-groups/${groupId}/members`, { deviceId }),
  removeGroupMember: (groupId: string, deviceId: string) =>
    request<DeviceGroup>('DELETE', `/api/device-groups/${groupId}/members/${deviceId}`),
  putGroupPolicy: (
    groupId: string,
    capabilityKey: string,
    effect: string,
    parameterPolicy: Record<string, unknown> | null,
  ) =>
    request<DeviceGroup>(
      'PUT',
      `/api/device-groups/${groupId}/capabilities/${encodeURIComponent(capabilityKey)}`,
      { effect, parameterPolicy },
    ),
  removeGroupPolicy: (groupId: string, capabilityKey: string) =>
    request<DeviceGroup>(
      'DELETE',
      `/api/device-groups/${groupId}/capabilities/${encodeURIComponent(capabilityKey)}`,
    ),
  listDevicePolicies: (deviceId: string) =>
    request<CapabilityPolicy[]>('GET', `/api/devices/${deviceId}/capability-policies`),
  putDevicePolicy: (
    deviceId: string,
    capabilityKey: string,
    effect: string,
    parameterPolicy: Record<string, unknown> | null,
  ) =>
    request<CapabilityPolicy>(
      'PUT',
      `/api/devices/${deviceId}/capability-policies/${encodeURIComponent(capabilityKey)}`,
      { effect, parameterPolicy },
    ),
  removeDevicePolicy: (deviceId: string, capabilityKey: string) =>
    request<void>(
      'DELETE',
      `/api/devices/${deviceId}/capability-policies/${encodeURIComponent(capabilityKey)}`,
    ),
  effectiveCapabilities: (deviceId: string) =>
    request<EffectiveCapability[]>('GET', `/api/devices/${deviceId}/effective-capabilities`),
  listOperations: () => request<CapabilityOperation[]>('GET', '/api/operations'),
  getOperation: (id: string) => request<CapabilityOperation>('GET', `/api/operations/${id}`),
  createOperation: (payload: {
    deviceId: string
    capabilityKey: string
    capabilityVersion: string
    params: Record<string, unknown>
    purpose: string
  }) => request<CapabilityOperation>('POST', '/api/operations', payload),
  approveOperation: (
    id: string,
    mode: string,
    ttlSeconds?: number,
    note?: string,
  ) =>
    request<CapabilityOperation>('POST', `/api/operations/${id}/approve`, {
      mode,
      ttlSeconds,
      note,
    }),
  rejectOperation: (id: string, note?: string) =>
    request<CapabilityOperation>('POST', `/api/operations/${id}/reject`, { note }),
  listConsents: () => request<CapabilityConsent[]>('GET', '/api/consents'),
  revokeConsent: (id: string) =>
    request<CapabilityConsent>('POST', `/api/consents/${id}/revoke`),
  listResources: () => request<CapabilityResource[]>('GET', '/api/resources'),
  revokeResource: (id: string) =>
    request<CapabilityResource>('POST', `/api/resources/${id}/revoke`),
}

const dateFormatter = new Intl.DateTimeFormat('zh-CN', {
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
})

export function formatDate(value?: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return dateFormatter.format(date)
}

export function formatDuration(seconds: number): string {
  if (seconds < 60) return `${seconds} 秒`
  if (seconds < 3600) return `${Math.round(seconds / 60)} 分钟`
  const hours = Math.floor(seconds / 3600)
  const minutes = Math.round((seconds % 3600) / 60)
  return minutes ? `${hours} 小时 ${minutes} 分钟` : `${hours} 小时`
}

export function secondsUntil(value?: string | null): number {
  if (!value) return 0
  const timestamp = Date.parse(value)
  if (Number.isNaN(timestamp)) return 0
  return Math.max(0, Math.floor((timestamp - Date.now()) / 1000))
}

export function statusLabel(status: string | null | undefined): string {
  const labels: Record<string, string> = {
    online: '在线',
    offline: '离线',
    pending: '待审批',
    installing: '安装中',
    active: '生效中',
    rejected: '已拒绝',
    expired: '已过期',
    install_failed: '安装失败',
    revoking: '吊销中',
    revoked: '已吊销',
    queued: '已入队',
    succeeded: '成功',
    failed: '失败',
    cancelled: '已取消',
    cleanup_queued: '清理中',
    cleanup_failed: '清理失败',
    cleaned: '已清理',
  }
  return status ? labels[status] ?? status : '—'
}
