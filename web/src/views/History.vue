<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ArrowRight } from '@lucide/vue'
import { exams, type Exam, type Page, type Active } from '../api/bank'
import { useSession } from '../stores/session'
type Row = {attemptId:string; closedAt:string; exam:Exam; total:number; correct:number; answered:number; subjective:number}
const session=useSession()
const rows=ref<Row[]>([]), next=ref<string>(), active=ref<Active>()
const error=ref(''), loading=ref(false)
async function load() {
  loading.value=true
  error.value=''
  try{
    active.value=await session.api<Active>('/active')
    const data=await session.api<Page<Row>>('/me/history'+(next.value?'?cursor='+next.value:''))
    rows.value.push(...data.items)
    next.value=data.nextCursor
  }catch(e){error.value=(e as Error).message}
  finally{loading.value=false}
}
onMounted(load)
</script>
<template>
  <main class="wrap study">
    <div class="titlebar"><h1>答题历史</h1><RouterLink to="/bank">开始练习 <ArrowRight/></RouterLink></div>
    <RouterLink class="resume" v-if="active?.mode==='DUEL'||active?.ticketId" to="/duel">返回竞技 <ArrowRight/></RouterLink>
    <RouterLink class="resume" v-else-if="active?.attemptId" :to="'/practice/'+active.attemptId">继续未完成的练习 <ArrowRight/></RouterLink>
    <div class="card list">
      <div v-if="error" role="alert">{{ error }} <button @click="load">重试</button></div>
      <p v-else-if="!loading&&!rows.length" class="empty">还没有已结束的练习，完成后可在这里回顾每道题。</p>
      <article v-for="row in rows" :key="row.attemptId">
        <div><strong>{{ exams[row.exam] }} · {{ row.total }} 道题</strong>
          <p class="muted">{{ new Date(row.closedAt).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai'}) }}</p></div>
        <span>已答 {{ row.answered }} 题　客观题答对 {{ row.correct }} / {{ row.answered-row.subjective }} 题
          <template v-if="row.subjective">　自评 {{ row.subjective }} 题</template></span>
        <RouterLink :to="'/practice/'+row.attemptId">查看解析 <ArrowRight/></RouterLink>
      </article>
      <button v-if="next" :disabled="loading" @click="load">加载更多</button>
      <p v-if="loading">加载中…</p>
    </div>
  </main>
</template>
