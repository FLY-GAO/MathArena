<script setup lang="ts">
import { computed, ref, onMounted } from 'vue'
import { LogOut, Pencil, Target, BookOpen, Calendar, Save } from '@lucide/vue'
import Checkin from '../components/Checkin.vue'
import { useSession } from '../stores/session'
import { type Me } from '../api/http'
import { useRouter } from 'vue-router'

const router = useRouter()
const session = useSession()
const name = ref(session.me!.nickname)
const goal = ref(session.me?.goal ? {...session.me.goal} : undefined)
const students = ref<number>()
const exams = { MATH_1: '数学一', MATH_2: '数学二', MATH_3: '数学三' }
const busy = ref(false)
const notice = ref('')
const error = ref('')
const dirty = computed(() => name.value !== session.me?.nickname ||
  JSON.stringify(goal.value) !== JSON.stringify(session.me?.goal))

async function save() {
  busy.value = true
  error.value = notice.value = ''
  try {
    const student = session.me!.role === 'STUDENT'
    session.me = await session.api<Me>(student ? '/me/settings' : '/me/profile', 'PUT',
      {nickname: name.value, goal: goal.value})
    name.value = session.me.nickname
    notice.value = '修改已保存'
  } catch (e) { error.value = (e as Error).message }
  finally { busy.value = false }
}

async function logout() {
  if (dirty.value && !confirm('修改尚未保存，仍要退出吗？')) return
  try {
    await session.logout()
    await router.replace('/login')
  } catch (e) { error.value = (e as Error).message }
}

onMounted(async () => {
  if (session.me?.role === 'ADMIN') {
    try { students.value = (await session.api<{students:number}>('/admin/overview')).students }
    catch (e) { error.value = (e as Error).message }
  }
})
</script>

<template>
  <div class="profile" v-if="session.me">
    <main class="wrap">
      <div class="titlebar"><h1>个人中心</h1><button :disabled="busy" @click="logout"><LogOut/>退出登录</button></div>
      <div class="columns">
        <form class="card settings" @submit.prevent="save">
          <label>昵称<span class="field"><Pencil/><input v-model.trim="name" required maxlength="40"/></span></label>
          <hr/>
          <template v-if="goal">
            <div class="row">学习目标
              <div class="options" role="group" aria-label="考试类型">
                <button type="button" v-for="(title, key) in exams" :key="key"
                  :aria-pressed="goal.exam === key" @click="goal.exam = key">{{ title }}</button>
              </div>
            </div>
            <label>目标分数<span class="field"><Target/><input type="number" min="0" max="150" required v-model.number="goal.targetScore"></span></label>
            <label>每日题量<span class="field"><BookOpen/><input type="number" min="1" max="200" required v-model.number="goal.dailyCount"></span></label>
            <label>目标日期<span class="field"><Calendar/><input type="date" required v-model="goal.examDay"/></span></label>
          </template>
          <div v-if="dirty || error || notice" role="status" :class="{error}">{{ error || (dirty ? '有未保存的修改' : notice) }}</div>
          <button class="primary" :disabled="busy"><Save/>{{ busy ? '保存中…' : '保存修改' }}</button>
        </form>
        <Checkin v-if="session.me.role === 'STUDENT'"/>
        <section class="card" v-else><h2>管理员概览</h2><p v-if="students !== undefined">学生账号 {{ students }} 个</p></section>
      </div>
    </main>
  </div>
</template>
