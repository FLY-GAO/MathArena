<script setup lang="ts">
import {ref,onMounted} from 'vue'
import {useSession} from '../stores/session'
import type {Page} from '../api/bank'
const session=useSession()
type Failed={eventId:string;causeCode:string;failures:number;lastFailedAt:string}
const items=ref<Failed[]>([]),cursor=ref<string>(),message=ref(''),busy=ref(false)
async function load(more=false){
  busy.value=true
  try{
    const res=await session.api<Page<Failed>>('/admin/failures'+(more?'?cursor='+cursor.value:''))
    items.value=more?[...items.value,...res.items]:res.items
    cursor.value=res.nextCursor
  }catch(e){message.value=(e as Error).message}finally{busy.value=false}
}
async function replay(row:Failed){
  const reason=prompt('请确认故障已排除，并填写重放原因')?.trim()
  if(!reason)return
  busy.value=true
  try{
    await session.api('/admin/failures/'+row.eventId+'/replay','POST',{reason})
    message.value='已按原事件编号重新排队，若再次失败会重新列出。'
    await load()
  }catch(e){message.value=(e as Error).message}finally{busy.value=false}
}
onMounted(()=>load())
</script>
<template>
  <main class="wrap study">
    <div class="titlebar"><h1>结算异常</h1><button class="link" :disabled="busy" @click="message='';load()">刷新</button></div>
    <p role="status">{{message}}</p>
    <section class="card list">
      <p class="empty" v-if="!items.length">{{busy?'正在读取…':message?'请查看上方提示':'没有待处理的失败事件'}}</p>
      <article v-for="r in items" :key="r.eventId">
        <div style="overflow-wrap:anywhere"><strong>{{r.causeCode}} · {{r.failures}} 次失败</strong>
          <p>{{r.eventId}}</p><p class="muted">{{new Date(r.lastFailedAt).toLocaleString('zh-CN')}}</p></div>
        <button class="link" :disabled="busy" @click="replay(r)">重放事件</button>
      </article>
      <button v-if="cursor" :disabled="busy" @click="load(true)">加载更多</button>
    </section>
  </main>
</template>
