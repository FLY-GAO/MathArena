<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { User, Lock, Eye, EyeOff, ArrowRight, Pencil } from '@lucide/vue'
import Brand from '../components/Brand.vue'
import Plot from '../components/Plot.vue'
import { useSession } from '../stores/session'
import { request } from '../api/http'

const session = useSession()
const router = useRouter()
const register = useRoute().path === '/register'
const login = ref(session.registeredLogin)
session.registeredLogin = ''
const nickname = ref('')
const password = ref('')
const visible = ref(false)
const busy = ref(false)
const error = ref('')
const notice = ref(login.value ? '注册成功，请登录' : '')

async function submit() {
  if (busy.value) return
  busy.value = true
  error.value = notice.value = ''
  try {
    if (register) {
      await request('/auth/register', 'POST', {
        login: login.value, nickname: nickname.value, password: password.value
      })
      session.registeredLogin = login.value
      await router.replace('/login')
    } else {
      await session.login(login.value, password.value)
      await router.replace('/me')
    }
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <main class="auth">
    <aside>
      <Brand/>
      <div class="diagram"><h2>每天一点，积累改变。</h2><Plot/></div>
    </aside>
    <section>
      <form @submit.prevent="submit">
        <h1>{{ register ? '创建账号' : '欢迎回来' }}</h1>
        <p>{{ register ? '注册你的研数竞技场学生账号' : '登录你的研数竞技场账号' }}</p>
        <label>账号
          <span class="field"><User/><input v-model.trim="login" required autocomplete="username"
            :pattern="register ? '[A-Za-z0-9_]{4,32}' : undefined" maxlength="32"
            :placeholder="register ? '4–32 位字母、数字或下划线' : '请输入账号'"></span>
        </label>
        <label v-if="register">昵称
          <span class="field"><Pencil/><input v-model.trim="nickname" required maxlength="40" autocomplete="nickname" placeholder="请输入昵称"></span>
        </label>
        <label for="password">密码</label>
        <span class="field"><Lock/><input id="password" v-model="password" required :type="visible ? 'text' : 'password'"
          :minlength="register ? 8 : undefined" maxlength="64" :autocomplete="register ? 'new-password' : 'current-password'"
          :placeholder="register ? '8–64 位，最多 72 字节' : '请输入密码'">
          <button type="button" :aria-label="visible ? '隐藏密码' : '显示密码'" @click="visible = !visible">
            <EyeOff v-if="visible"/><Eye v-else/>
          </button>
        </span>
        <div v-if="error || notice" role="status" :class="{error}">{{ error || notice }}</div>
        <button class="primary" :disabled="busy">{{ busy ? '请稍候…' : register ? '注册' : '登录' }} <ArrowRight/></button>
        <footer>{{ register ? '已有账号？' : '还没有账号？' }}
          <RouterLink :to="register ? '/login' : '/register'">{{ register ? '立即登录' : '立即注册' }}</RouterLink>
        </footer>
      </form>
    </section>
  </main>
</template>
