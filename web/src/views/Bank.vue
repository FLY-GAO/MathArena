<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Star, ArrowRight, Shuffle, SlidersHorizontal } from '@lucide/vue'
import { exams, kinds, subjects, type Point, type Preview, type Page, type Active } from '../api/bank'
import { useSession } from '../stores/session'
import Formula from '../components/Formula.vue'

const router = useRouter()
const favorites = useRoute().path === '/favorites'
const session = useSession()
const exam = ref(session.me?.goal?.exam || 'MATH_1')
const subject = ref(''), chapter = ref(''), point = ref(''), difficulty = ref(''), kind = ref('')
const points = ref<Point[]>([]), rows = ref<Preview[]>([])
const inScope = (p:Point) => !(exam.value==='MATH_2' && p.subject==='PROBABILITY_STATS') && (!subject.value || p.subject===subject.value)
const chapters = computed(() => points.value.filter(p => !p.parentId && inScope(p)))
const topics = computed(() => points.value.filter(p => p.parentId && inScope(p) &&
    (!chapter.value || p.parentId === chapter.value)))
const filter = computed(() => ({
  exam:exam.value, syllabusYear:2027, subject:subject.value || undefined, pointId:point.value || undefined,
  chapterId:chapter.value || undefined, difficulty:difficulty.value ? Number(difficulty.value) : undefined,
  kind:kind.value || undefined
}))
const active = ref<Active>()
const count = ref(5), loading = ref(false), busy = ref(false), error = ref('')
const next = ref<string>(), offset = ref(0)
const visible = computed(() => rows.value.slice(offset.value, offset.value + 8))
let version = 0

async function load() {
  const seq = ++version
  loading.value = true
  error.value = ''
  try {
    const query = new URLSearchParams({year:'2027',limit:'100',favorite:String(favorites)})
    Object.entries(filter.value).forEach(([k,v]) => { if (v !== undefined && k !== 'syllabusYear') query.set(k,String(v)) })
    const result = await session.api<Page<Preview>>('/questions?'+query)
    if (seq !== version) return
    rows.value = result.items
    offset.value = 0
    next.value = result.nextCursor
    count.value = Math.min(5,rows.value.length || 1)
  } catch(e) { if (seq === version) { rows.value=[]; error.value=(e as Error).message } }
  finally { if (seq === version) loading.value = false }
}
async function more() {
  const seq = version
  try {
    if (offset.value+8>=rows.value.length && next.value) {
      const query = new URLSearchParams({cursor:next.value,year:'2027',limit:'100',favorite:String(favorites)})
      Object.entries(filter.value).forEach(([k,v])=>{ if (v!==undefined && k!=='syllabusYear') query.set(k,String(v)) })
      const page = await session.api<Page<Preview>>('/questions?'+query)
      if (seq!==version) return
      rows.value.push(...page.items)
      next.value=page.nextCursor
    }
    if (offset.value+8<rows.value.length) offset.value+=8
  } catch(e) { error.value=(e as Error).message }
}
async function refresh() {
  try {
    // 预取所有学科的目录，切换考类时在本地联动筛选。
    points.value = await session.api<Point[]>('/points?exam=MATH_1&year=2027')
    active.value = await session.api<Active>('/active')
    await load()
  } catch(e) { error.value=(e as Error).message }
}
onMounted(refresh)
watch(filter,load)
watch(subject,()=>{ chapter.value=''; point.value='' })
watch(chapter,()=>{ point.value='' })
watch(exam,()=>{
  if(exam.value==='MATH_2' && subject.value==='PROBABILITY_STATS') subject.value=''
  if (!chapters.value.some(p=>p.id===chapter.value)) chapter.value=''
  if (!topics.value.some(p=>p.id===point.value)) point.value=''
})

async function toggle(row:Preview) {
  try {
    await session.api('/me/favorites/'+row.questionId,row.favorite?'DELETE':'PUT')
    row.favorite=!row.favorite
    if (favorites) await load()
  } catch(e) { error.value=(e as Error).message }
}
async function start(id?:string) {
  if (busy.value) return
  busy.value=true
  try {
    const result = await session.api<Active>('/practices','POST',{
      filter:filter.value,source:favorites?'FAVORITE':id?'FREE':point.value?'TOPIC':'RANDOM',
      count:id?1:count.value,questionIds:id?[id]:undefined
    })
    await router.push('/practice/'+result.attemptId)
  } catch(e) {
    error.value=(e as Error).message
    active.value=await session.api<Active>('/active').catch(()=>active.value)
  } finally { busy.value=false }
}
</script>

<template>
  <main class="wrap study">
    <div class="titlebar">
      <h1>{{ favorites?'我的收藏':'题库中心' }}</h1>
      <div class="options"><button v-for="(label,k) in exams" :key="k" :aria-pressed="exam===k" @click="exam=k">{{ label }}</button></div>
    </div>
    <section class="card filters">
      <div class="filterrow">
        <label>科目<select v-model="subject"><option value="">全部科目</option><option v-for="(v,k) in subjects" :key="k" :value="k" :disabled="exam==='MATH_2' && k==='PROBABILITY_STATS'">{{ v }}</option></select></label>
        <label>章节<select v-model="chapter"><option value="">全部章节</option><option v-for="c in chapters" :value="c.id" :key="c.id">{{ c.title }}</option></select></label>
        <label>知识点<select v-model="point"><option value="">全部知识点</option><option v-for="p in topics" :value="p.id" :key="p.id">{{ p.title }}</option></select></label>
        <label>题型<select v-model="kind"><option value="">全部题型</option><option v-for="(v,k) in kinds" :value="k" :key="k">{{ v }}</option></select></label>
        <label>难度<select v-model="difficulty"><option value="">全部难度</option><option v-for="n in 5" :value="n" :key="n">{{ n }} 级</option></select></label>
      </div>
      <div class="spread">
        <span class="muted"><SlidersHorizontal/> {{ loading?'正在筛选…':'已筛选 '+rows.length+(next?'+':'')+' 道题' }}</span>
        <RouterLink v-if="active?.ticketId || active?.mode==='DUEL'" class="primary" to="/duel">返回竞技 <ArrowRight/></RouterLink>
        <RouterLink v-else-if="active?.attemptId" class="primary" :to="'/practice/'+active.attemptId">继续上次练习 <ArrowRight/></RouterLink>
        <form v-else class="inline" @submit.prevent="start()">
          <label>题量 <input type="number" min="1" :max="Math.min(rows.length,50)" v-model.number="count" required></label>
          <button class="primary" :disabled="!rows.length || loading || busy"><Shuffle/>{{ point?'专项练习':'随机组卷' }}</button>
        </form>
      </div>
    </section>
    <div role="alert" v-if="error">{{ error }} <button @click="refresh">重试</button></div>
    <section class="card list" v-if="!loading">
      <p v-if="!rows.length" class="empty">{{ favorites?'当前范围还没有收藏，点击题目旁的星标即可收藏。':'没有符合条件的题目，请调整筛选条件。' }}</p>
      <article v-for="row in visible" :key="row.questionId">
        <div>
          <div class="meta"><b>{{ kinds[row.current.kind] }}</b>{{ points.find(p=>p.id===row.current.pointIds[0])?.title }} · 难度 {{ row.current.difficulty }}</div>
          <Formula :text="row.current.stem"/>
        </div>
        <div class="inline">
          <button :aria-label="row.favorite?'取消收藏':'收藏'" class="star" :class="{marked:row.favorite}" @click="toggle(row)">
            <Star :fill="row.favorite?'currentColor':'none'"/>
          </button>
          <button class="link" :disabled="busy || !!active?.attemptId || !!active?.ticketId" @click="start(row.questionId)">做题 <ArrowRight/></button>
        </div>
      </article>
      <div class="pager" v-if="rows.length>8">
        <button :disabled="!offset" @click="offset-=8">上一页</button>
        第 {{ offset/8+1 }} 页
        <button :disabled="offset+8>=rows.length&&!next" @click="more">下一页</button>
      </div>
    </section>
  </main>
</template>
