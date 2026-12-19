<script setup lang="ts">
import { computed, ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowRight, CheckCircle, CircleX, BookOpen, ChevronLeft } from '@lucide/vue'
import Formula from '../components/Formula.vue'
import { useSession } from '../stores/session'
import { type Snapshot, type Item, type Feedback, kinds } from '../api/bank'

const session = useSession()
const path = '/attempts/'+useRoute().params.id
const items = ref<Item[]>([])
const done = ref(false)
const index = ref(0)
const current = computed(()=>items.value[index.value])
const feedback = computed(()=>current.value?.feedback)
const inputs = ref<Record<number,string>>({})
const busy = ref(false), error = ref(''), loading = ref(true)
const answered = computed(()=>items.value.filter(i=>i.feedback).length)
const objective = computed(()=>items.value.filter(i=>i.feedback && i.feedback.verdict!=='SELF_REVIEW'))
const correct = computed(()=>objective.value.filter(i=>i.feedback?.verdict==='CORRECT').length)
const verdict = {CORRECT:'回答正确',WRONG:'回答错误',SELF_REVIEW:'对照参考解答自评'}
const last = new Map<number,{key:ReturnType<typeof crypto.randomUUID>;value:string}>()

async function load() {
  loading.value = true
  error.value = ''
  try {
    const result = await session.api<Snapshot>(path)
    items.value = result.items
    done.value = result.state==='FINISHED'
    index.value = Math.max(0,items.value.findIndex(i=>!i.feedback&&!done.value))
  } catch(e){ error.value=(e as Error).message }
  finally{ loading.value=false }
}
onMounted(load)

async function submit() {
  const item = current.value
  const value = inputs.value[item.slot]?.trim()
  if (!value || busy.value || done.value || item.feedback) return
  busy.value=true
  error.value=''
  const previous=last.get(item.slot)
  const key=previous?.value===value?previous.key:crypto.randomUUID()
  last.set(item.slot,{key,value})
  try {
    const receipt=await session.api<{feedback:Feedback}>(path+'/items/'+item.slot+'/answers','POST',{value},key)
    item.myValue=value
    item.feedback=receipt.feedback
    if (answered.value===items.value.length) done.value=true
  } catch(e) { error.value=(e as Error).message }
  finally { busy.value=false }
}

async function finish() {
  if (!confirm('交卷后不能继续作答，未作答的题目不显示解析。确定交卷吗？')) return
  busy.value=true
  try {
    await session.api(path+'/finish','POST')
    done.value=true
    error.value=''
  } catch(e) { error.value=(e as Error).message }
  finally { busy.value=false }
}
function move(i:number) {
  index.value=i
  error.value=''
  window.scrollTo(0,0)
}
</script>
<template>
  <main class="wrap study">
    <div class="titlebar"><h1>{{ done?'练习回顾':'单人练习' }}</h1>
      <RouterLink to="/bank"><ChevronLeft/>返回题库</RouterLink>
    </div>
    <p v-if="loading">正在读取练习…</p>
    <div v-if="error" role="alert">{{ error }} <button @click="load">重新读取</button></div>
    <div v-if="current" class="reader">
      <article class="card">
        <div class="meta"><b>{{ kinds[current.question.kind] }}</b>第 {{ current.slot }} / {{ items.length }} 题 · 难度 {{ current.question.difficulty }}</div>
        <h2 class="stem"><Formula :text="current.question.stem"/></h2>
        <form @submit.prevent="submit">
          <fieldset :disabled="busy||done||!!feedback">
            <template v-if="current.question.kind==='SINGLE'">
              <label v-for="opt in current.question.options" :key="opt.id" class="choice"
                :class="{selected:(current.myValue||inputs[current.slot])===opt.id, right:feedback?.expected===opt.id}">
                <input type="radio" :name="'slot'+current.slot" :value="opt.id"
                  :checked="(current.myValue||inputs[current.slot])===opt.id" @change="inputs[current.slot]=opt.id">
                <b>{{ opt.id }}</b><Formula :text="opt.text"/>
              </label>
            </template>
            <template v-else-if="!done&&!feedback">
              <label v-if="current.question.kind==='NUMERIC'">你的答案
                <input v-model="inputs[current.slot]" class="answer" autocomplete="off" placeholder="输入整数、小数或分数，如 1/2" required>
              </label>
              <label v-else>你的解答<textarea v-model="inputs[current.slot]" rows="5" maxlength="4000" required/></label>
            </template>
          </fieldset>
          <button v-if="!feedback&&!done" class="primary" :disabled="busy||!inputs[current.slot]?.trim()">{{ busy?'正在提交…':'提交答案' }}</button>
        </form>
        <section v-if="feedback" class="feedback">
          <h3 :class="feedback.verdict">
            <CircleX v-if="feedback.verdict==='WRONG'"/><BookOpen v-else-if="feedback.verdict==='SELF_REVIEW'"/><CheckCircle v-else/>
            {{ verdict[feedback.verdict] }}
          </h3>
          <p>你的答案　{{ current.myValue }}</p>
          <p>参考答案　<Formula :text="feedback.expected"/></p>
          <h3>分步解析</h3>
          <ol><li v-for="(step,i) in feedback.steps" :key="i"><Formula :text="step"/></li></ol>
          <div class="note"><Formula :text="feedback.explanation"/></div>
        </section>
        <p v-else-if="done" class="muted">本题未作答，重新练习后可查看解析。</p>
        <div class="spread actions">
          <button :disabled="busy||!index" @click="move(index-1)">上一题</button>
          <button v-if="index+1<items.length" class="link" :disabled="busy" @click="move(index+1)">下一题 <ArrowRight/></button>
          <RouterLink v-else-if="done" to="/history">查看答题历史 <ArrowRight/></RouterLink>
          <button v-else class="link" :disabled="busy" @click="move(items.findIndex(i=>!i.feedback))">回到未答题</button>
        </div>
      </article>
      <aside class="card sheet">
        <h2>答题卡</h2>
        <p>已答 {{ answered }} / {{ items.length }} 题</p>
        <div><button v-for="(item,i) in items" :key="item.slot" :disabled="busy"
          :class="[item.feedback?.verdict,{here:index===i}]" :aria-label="'第 '+item.slot+' 题'+(item.feedback?' '+verdict[item.feedback.verdict]:' 未答')" @click="move(i)">{{ item.slot }}</button></div>
        <p v-if="objective.length">客观题答对 {{ correct }} / {{ objective.length }} 题</p>
        <button v-if="!done" :disabled="busy" @click="finish">提前交卷</button>
        <RouterLink v-else to="/bank">再练一组 <ArrowRight/></RouterLink>
      </aside>
    </div>
  </main>
</template>
