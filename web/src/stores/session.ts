import { ref } from 'vue'
import { defineStore } from 'pinia'
import { request, ApiError, type Me, type Token } from '../api/http'

const channel = new BroadcastChannel('matharena-session')
async function exclusive<T>(run: () => Promise<T>): Promise<T> {
  return navigator.locks ? await navigator.locks.request('ma-cookie', run) : await run()
}

export const useSession = defineStore('session', () => {
  const me = ref<Me>()
  const registeredLogin = ref('')
  let access = ''
  let rotation: Promise<void> | undefined
  let generation = 0

  function clear() {
    generation++
    me.value = undefined
    access = ''
  }

  channel.onmessage = () => {
    clear()
    window.location.replace('/login')
  }

  function refresh() {
    if (!rotation) {
      const before = generation
      rotation = exclusive(async () => {
        const token = await request<Token>('/auth/refresh', 'POST')
        if (before === generation) access = token.accessToken
      }).finally(() => { rotation = undefined })
    }
    return rotation
  }

  async function api<T>(path: string, method = 'GET', body?: unknown,
                        key = method === 'GET' ? undefined : crypto.randomUUID()): Promise<T> {
    const before = generation
    const sent = access
    try {
      const result = await request<T>(path, method, body, sent, key)
      if (before !== generation) throw new Error('登录账号已改变')
      return result
    } catch (e) {
      if (!(e instanceof ApiError) || e.status !== 401 || before !== generation) throw e
      if (e.code === 'ACCESS_EXPIRED') {
        try {
          if (sent === access) await refresh()
          if (before !== generation) throw new Error('登录账号已改变')
          return await request<T>(path, method, body, access, key)
        } catch (retry) {
          if (!(retry instanceof ApiError) || retry.status !== 401) throw retry
        }
      }
      clear()
      if (!['/login','/register'].includes(location.pathname)) location.replace('/login')
      throw e
    }
  }

  async function restore() {
    try {
      await refresh()
      me.value = await api<Me>('/me')
    } catch (e) {
      if (!(e instanceof ApiError && e.status === 401)) throw e
      clear()
    }
  }

  async function login(login: string, password: string) {
    const token = await exclusive(() => request<Token>('/auth/login', 'POST', { login, password }))
    access = token.accessToken
    me.value = await api<Me>('/me')
    channel.postMessage('changed')
  }

  async function logout() {
    await exclusive(() => request('/auth/logout', 'POST'))
    clear()
    channel.postMessage('logout')
  }

  return { me, registeredLogin, restore, login, logout, api }
})
