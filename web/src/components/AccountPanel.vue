<script setup lang="ts">
import { onMounted, ref } from 'vue'
import QRCode from 'qrcode'

import { api, ApiError, formatDate, type LoginHistoryEntry, type SessionInfo, type TotpSetup, type User } from '../api'

const user = ref<User | null>(null)
const totpEnabled = ref(false)
const setup = ref<TotpSetup | null>(null)
const qrImage = ref('')
const totpCode = ref('')
const disableCode = ref('')
const currentPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const sessions = ref<SessionInfo[]>([])
const history = ref<LoginHistoryEntry[]>([])
const busy = ref(false)
const error = ref('')
const notice = ref('')
const copiedSecret = ref(false)

async function load() {
  try {
    const [profile, sessionList, entries] = await Promise.all([
      api.me(),
      api.listSessions(),
      api.loginHistory(),
    ])
    user.value = profile
    totpEnabled.value = Boolean(profile.totpEnabled)
    sessions.value = sessionList
    history.value = entries
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

function clearMessages() {
  error.value = ''
  notice.value = ''
}

async function startTotpSetup() {
  busy.value = true
  clearMessages()
  try {
    const result = await api.startTotpSetup()
    setup.value = result
    qrImage.value = await QRCode.toDataURL(result.otpauthUri, { margin: 1, width: 220 })
    totpCode.value = ''
    copiedSecret.value = false
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = false
  }
}

function cancelTotpSetup() {
  setup.value = null
  qrImage.value = ''
  totpCode.value = ''
  copiedSecret.value = false
}

async function confirmTotp() {
  busy.value = true
  clearMessages()
  try {
    await api.confirmTotp(totpCode.value.trim())
    setup.value = null
    qrImage.value = ''
    totpCode.value = ''
    notice.value = '两步验证已开启。'
    await load()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = false
  }
}

async function disableTotp() {
  busy.value = true
  clearMessages()
  try {
    await api.disableTotp(disableCode.value.trim())
    disableCode.value = ''
    notice.value = '两步验证已关闭。'
    await load()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = false
  }
}

async function copySecret() {
  if (!setup.value) return
  try {
    await navigator.clipboard.writeText(setup.value.secret)
    copiedSecret.value = true
    window.setTimeout(() => (copiedSecret.value = false), 2000)
  } catch {
    copiedSecret.value = false
  }
}

async function changePassword() {
  clearMessages()
  if (newPassword.value !== confirmPassword.value) {
    error.value = '两次输入的新密码不一致'
    return
  }
  busy.value = true
  try {
    await api.changePassword(currentPassword.value, newPassword.value)
    currentPassword.value = ''
    newPassword.value = ''
    confirmPassword.value = ''
    notice.value = '密码已修改。'
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = false
  }
}

async function revokeSession(session: SessionInfo) {
  busy.value = true
  clearMessages()
  try {
    await api.revokeSession(session.id)
    await load()
    notice.value = '会话已吊销。'
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = false
  }
}

function clientLabel(clientType: string | null) {
  if (clientType === 'web') return 'Web'
  if (clientType === 'phone') return '手机'
  if (clientType === 'desktop') return '桌面'
  return clientType || '未知'
}

function deviceLabel(info: Record<string, unknown>) {
  const userAgent = info.userAgent
  if (typeof userAgent === 'string' && userAgent.trim()) return userAgent
  if (Object.keys(info).length) return JSON.stringify(info)
  return '—'
}

function resultLabel(result: string) {
  return result === 'success' ? '成功' : '失败'
}

function reasonLabel(entry: LoginHistoryEntry) {
  if (entry.result === 'success') return ''
  switch (entry.reason) {
    case 'bad password or inactive user':
      return '密码错误或账号不可用'
    case 'unknown user':
      return '用户不存在'
    case 'session limit reached':
      return '会话数已满'
    case 'totp_required':
      return '缺少两步验证码'
    case 'invalid_totp':
      return '两步验证码错误'
    default:
      return entry.reason || ''
  }
}

onMounted(() => {
  void load()
})
</script>

<template>
  <section class="panel">
    <div class="panel-heading">
      <div>
        <h2>账号安全</h2>
        <p class="muted">管理两步验证、密码、登录会话和登录历史。</p>
      </div>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="notice" class="hint">{{ notice }}</p>

    <div class="account-grid">
      <div class="card">
        <div class="card-head">
          <div>
            <h3>两步验证</h3>
            <p class="muted">可选。开启后，登录时还需要验证器生成的 6 位验证码。</p>
          </div>
          <span class="badge" :class="totpEnabled ? 'status-active' : ''">
            {{ totpEnabled ? '已开启' : '未开启' }}
          </span>
        </div>

        <template v-if="!totpEnabled">
          <div v-if="!setup">
            <p class="muted">
              绑定到常见验证器 App。开启前需要先扫二维码或手动输入密钥，然后输入验证器当前验证码确认。
            </p>
            <button class="btn btn-primary" type="button" :disabled="busy" @click="startTotpSetup">
              {{ busy ? '请稍候…' : '开启两步验证' }}
            </button>
          </div>
          <div v-else class="totp-setup">
            <p class="muted">在验证器里添加这个账号：</p>
            <img v-if="qrImage" class="totp-qr" :src="qrImage" alt="两步验证二维码" />
            <div class="secret-row">
              <span class="muted">手动输入密钥</span>
              <code class="mono totp-secret">{{ setup.secret }}</code>
              <button class="btn btn-ghost btn-small" type="button" @click="copySecret">
                {{ copiedSecret ? '已复制' : '复制' }}
              </button>
            </div>
            <label class="field">
              <span>验证器当前验证码</span>
              <input
                v-model="totpCode"
                class="input mono"
                inputmode="numeric"
                autocomplete="one-time-code"
                maxlength="6"
                placeholder="6 位验证码"
              />
            </label>
            <div class="account-actions">
              <button class="btn btn-primary" type="button" :disabled="busy || totpCode.trim().length !== 6" @click="confirmTotp">
                确认开启
              </button>
              <button class="btn btn-ghost" type="button" :disabled="busy" @click="cancelTotpSetup">取消</button>
            </div>
          </div>
        </template>

        <template v-else>
          <p class="muted">当前账号已开启两步验证。关闭前需要输入验证器里的当前验证码。</p>
          <label class="field">
            <span>当前验证码</span>
            <input
              v-model="disableCode"
              class="input mono"
              inputmode="numeric"
              autocomplete="one-time-code"
              maxlength="6"
              placeholder="6 位验证码"
            />
          </label>
          <button class="btn btn-primary" type="button" :disabled="busy || disableCode.trim().length !== 6" @click="disableTotp">
            关闭两步验证
          </button>
        </template>
      </div>

      <div class="card">
        <div class="card-head">
          <div>
            <h3>修改密码</h3>
            <p class="muted">如果忘记密码或两步验证无法使用，管理员可在服务端机器运行 reset-password 命令生成一次性随机密码。</p>
          </div>
        </div>
        <form class="stack" @submit.prevent="changePassword">
          <label class="field">
            <span>当前密码</span>
            <input v-model="currentPassword" class="input" type="password" autocomplete="current-password" required />
          </label>
          <label class="field">
            <span>新密码</span>
            <input v-model="newPassword" class="input" type="password" autocomplete="new-password" minlength="8" required />
          </label>
          <label class="field">
            <span>确认新密码</span>
            <input v-model="confirmPassword" class="input" type="password" autocomplete="new-password" minlength="8" required />
          </label>
          <button class="btn btn-primary" type="submit" :disabled="busy">修改密码</button>
        </form>
      </div>
    </div>

    <div class="card account-section">
      <div class="card-head">
        <div>
          <h3>登录会话</h3>
          <p class="muted">每个客户端类型按配置限制同时登录数；可以吊销其他设备上的会话。</p>
        </div>
      </div>
      <div v-if="!sessions.length" class="empty">没有活跃会话。</div>
      <div v-else class="list">
        <div v-for="session in sessions" :key="session.id" class="security-row">
          <span>
            <strong>{{ clientLabel(session.clientType) }}</strong>
            <span class="muted"> · {{ session.ip || '—' }}</span>
            <span class="muted session-agent" :title="deviceLabel(session.deviceInfo)">
              {{ deviceLabel(session.deviceInfo) }}
            </span>
          </span>
          <span class="muted">登录 {{ formatDate(session.loginAt) }}</span>
          <span class="muted">到期 {{ formatDate(session.expiresAt) }}</span>
          <span v-if="session.current" class="badge status-active">当前</span>
          <button
            v-else
            class="btn btn-ghost btn-small"
            type="button"
            :disabled="busy"
            @click="revokeSession(session)"
          >
            吊销
          </button>
        </div>
      </div>
    </div>

    <div class="card account-section">
      <div class="card-head">
        <div>
          <h3>登录历史</h3>
          <p class="muted">最近 50 次登录尝试，包括成功和失败。</p>
        </div>
      </div>
      <div v-if="!history.length" class="empty">没有登录历史。</div>
      <div v-else class="list">
        <div v-for="entry in history" :key="entry.id" class="security-row">
          <span>
            <strong>{{ formatDate(entry.occurredAt) }}</strong>
            <span class="muted"> · {{ clientLabel(entry.clientType) }}</span>
            <span class="muted"> · {{ entry.ip || '—' }}</span>
          </span>
          <span class="muted session-agent" :title="deviceLabel(entry.deviceInfo)">
            {{ deviceLabel(entry.deviceInfo) }}
          </span>
          <span class="badge" :class="entry.result === 'success' ? 'status-active' : 'status-revoked'">
            {{ resultLabel(entry.result) }}
          </span>
          <span class="muted">{{ reasonLabel(entry) }}</span>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.account-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 1rem;
}

.account-section {
  margin-top: 1rem;
}

.totp-setup {
  display: grid;
  gap: 0.75rem;
  justify-items: start;
}

.totp-qr {
  width: 220px;
  height: 220px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: #fff;
  image-rendering: pixelated;
}

.totp-secret {
  padding: 0.25rem 0.4rem;
  border-radius: 6px;
  background: var(--surface-soft);
  word-break: break-all;
  font-size: 0.8rem;
}

.secret-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.account-actions {
  display: flex;
  gap: 0.5rem;
}

.security-row {
  display: grid;
  grid-template-columns: minmax(0, 1.6fr) minmax(0, 1.2fr) auto auto;
  align-items: center;
  gap: 0.65rem;
  padding: 0.65rem 0.8rem;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--surface);
  font-size: 0.84rem;
}

.session-agent {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 100%;
  font-size: 0.78rem;
}

@media (max-width: 900px) {
  .account-grid {
    grid-template-columns: 1fr;
  }

  .security-row {
    grid-template-columns: 1fr;
    align-items: start;
  }
}
</style>
