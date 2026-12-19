<script setup lang="ts">
import { ref, watch, onUnmounted } from 'vue'
import { CalendarCheck, ChevronLeft, ChevronRight, Check } from '@lucide/vue'
import { useSession } from '../stores/session'
import { calendar, shanghaiDay } from '../calendar'
import type { Me } from '../api/http'

const session = useSession()
const today = ref(shanghaiDay())
const page = ref(calendar(today.value))
const checked = ref<string[]>([])
const error = ref('')
const busy = ref(false)
const loading = ref(false)
let revision = 0

async function load() {
  const current = ++revision
  loading.value = true
  error.value = ''
  checked.value = []
  try {
    const rows = await session.api<{studyDay:string}[]>('/me/checkins?from=' + page.value.from + '&to=' + page.value.to)
    if (current === revision) checked.value = rows.map(row => row.studyDay)
  } catch (e) {
    if (current === revision) error.value = (e as Error).message
  } finally {
    if (current === revision) loading.value = false
  }
}

watch(page, load, { immediate: true })

async function checkin() {
  busy.value = true
  try {
    const result = await session.api<{studyDay:string;streak:number}>('/me/checkins', 'POST')
    if (session.me) {
      session.me.checkedToday = true
      session.me.streak = result.streak
    }
    today.value = result.studyDay
    page.value = calendar(result.studyDay)
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}

const timer = setInterval(async () => {
  if (shanghaiDay() === today.value) return
  try {
    session.me = await session.api<Me>('/me')
    today.value = shanghaiDay()
    page.value = calendar(today.value)
  } catch (e) { error.value = (e as Error).message }
}, 30000)
onUnmounted(() => clearInterval(timer))
</script>

<template>
  <section class="card attendance" v-if="session.me">
    <h2><CalendarCheck/>学习打卡</h2>
    <p>连续打卡 <strong>{{ session.me.streak }}</strong> 天</p>
    <button class="primary" :disabled="busy || session.me.checkedToday" @click="checkin">
      <Check/>{{ session.me.checkedToday ? '今日已打卡' : busy ? '提交中…' : '今日打卡' }}
    </button>
    <hr>
    <div class="switch">
      <button aria-label="上个月" @click="page = calendar(page.month, -1)"><ChevronLeft/></button>
      <b>{{ page.month.slice(0,4) }}年{{ Number(page.month.slice(5)) }}月</b>
      <button aria-label="下个月" @click="page = calendar(page.month, 1)"><ChevronRight/></button>
    </div>
    <div v-if="error" class="error" role="status">{{ error }} <button @click="load">重新加载</button></div>
    <div class="days" :aria-busy="loading">
      <small v-for="d in '一二三四五六日'" :key="d">{{ d }}</small>
      <span v-for="i in page.offset" :key="i"/>
      <span v-for="(d,i) in page.days" :key="d" :class="{today:d===today, done:checked.includes(d)}"
            :aria-label="d + (checked.includes(d) ? ' 已打卡' : '')">{{ i+1 }}</span>
    </div>
  </section>
</template>
