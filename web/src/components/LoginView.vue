<script setup lang="ts">
import { ref } from 'vue'

import { api, ApiError, setToken, type User } from '../api'

const props = defineProps<{ mode: 'login' | 'setup' }>()
const emit = defineEmits<{ authenticated: [user: User] }>()

const setupToken = ref('')
const username = ref('admin')
const password = ref('')
const busy = ref(false)
const error = ref('')

async function submit() {
  error.value = ''
  busy.value = true
  try {
    const result =
      props.mode === 'setup'
        ? await api.setup(setupToken.value.trim(), username.value.trim(), password.value)
        : await api.login(username.value.trim(), password.value)
    setToken(result.token)
    emit('authenticated', result.user)
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="login-shell">
    <form class="login-card" @submit.prevent="submit">
      <div class="login-mark">DOM</div>
      <h1>{{ mode === 'setup' ? '创建管理员' : '登录管理台' }}</h1>
      <p class="muted">
        {{ mode === 'setup'
          ? '首次启动。令牌在服务端的 data/setup-token（或 DOM_SETUP_TOKEN_FILE 指定的文件）里。'
          : '设备操作管理平台 · 局域网自托管' }}
      </p>

      <label v-if="mode === 'setup'" class="field">
        <span>首次设置令牌</span>
        <input v-model="setupToken" class="input mono" autocomplete="off" required />
      </label>
      <label class="field">
        <span>用户名</span>
        <input v-model="username" class="input" autocomplete="username" required />
      </label>
      <label class="field">
        <span>密码</span>
        <input
          v-model="password"
          class="input"
          type="password"
          :autocomplete="mode === 'setup' ? 'new-password' : 'current-password'"
          minlength="8"
          required
        />
      </label>
      <p v-if="error" class="error">{{ error }}</p>
      <button class="btn btn-primary btn-block" type="submit" :disabled="busy">
        {{ busy ? '请稍候…' : mode === 'setup' ? '创建并进入' : '登录' }}
      </button>
      <p v-if="mode === 'login'" class="hint">
        2FA 与各端会话数控制将在 M3 加入；M2 先保证授权与密钥闭环。
      </p>
    </form>
  </div>
</template>
