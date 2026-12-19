<script setup lang="ts">
import { computed, ref, onMounted } from 'vue'
import { Plus, ArrowRight } from '@lucide/vue'
import { type Point, type Page, type Exam, type Subject, type Kind, subjects, kinds, exams } from '../api/bank'
import { useSession } from '../stores/session'
import Formula from '../components/Formula.vue'

interface Draft {
  stableCode:string; kind:Kind; difficulty:number; exams:Exam[]; primaryPointId:string
  options:{id:string;text:string}[]; stem:string; expected:string; steps:string[]
  explanation:string; sourceNote:string
}
interface Version { questionId:string; versionId:string; revision:number; versionNo:number; status:string; content:Draft }
interface Batch { id:string; state:string; rowCount:number; errors:{row:number;reason:string}[] }
const statuses:Record<string,string> = {DRAFT:'待审核',PUBLISHED:'已发布',ARCHIVED:'已归档',REJECTED:'已退回'}
const session=useSession()
const points=ref<Point[]>([]), versions=ref<Version[]>([]), state=ref(''), cursor=ref<string>()
const screen=ref('版本管理'), error=ref(''), message=ref(''), busy=ref(false)
const importText=ref(''), batch=ref<Batch>()
const pointForm=ref({title:'',code:'',parentId:'',subject:'CALCULUS' as Subject})
const chapters=computed(()=>points.value.filter(p=>!p.parentId && p.enabled))
const topics=computed(()=>points.value.filter(p=>p.enabled && chapters.value.some(c=>c.id===p.parentId)))
const tabs=['版本管理','录入题目','知识点管理','批量导入']
function empty():Draft {
  return {stableCode:'',kind:'SINGLE',difficulty:2,exams:['MATH_1'],primaryPointId:'',
    options:[...'ABCD'].map(id=>({id,text:''})),stem:'',expected:'',steps:[],explanation:'',sourceNote:''}
}
const draft=ref(empty()), steps=ref('')
function open(tab:string) {
  screen.value=tab
  error.value=message.value=''
  if(tab==='录入题目') { draft.value=empty(); steps.value='' }
}
function edit(item:Draft) {
  open('录入题目')
  draft.value={...JSON.parse(JSON.stringify(item)),options:item.options.length?item.options.map(o=>({...o})):empty().options}
  steps.value=item.steps.join('\n')
  window.scrollTo(0,0)
}
async function run(task:()=>Promise<void>){
  busy.value=true
  error.value=message.value=''
  try{await task()}catch(e){error.value=(e as Error).message}
  finally{busy.value=false}
}
async function loadPoints() { points.value=await session.api<Point[]>('/admin/points') }
async function load(more=false) {
  const query=new URLSearchParams()
  if(state.value) query.set('state',state.value)
  if(more && cursor.value) query.set('cursor',cursor.value)
  const page=await session.api<Page<Version>>('/admin/versions?'+query)
  versions.value=more?[...versions.value,...page.items]:page.items
  cursor.value=page.nextCursor
}
onMounted(()=>run(async()=>{await loadPoints();await load()}))
async function save(){
  const d=draft.value
  await session.api('/admin/versions','POST',{...d,options:d.kind==='SINGLE'?d.options:[],
    steps:steps.value.split('\n').filter(s=>s.trim()),pointIds:[d.primaryPointId],rule:d.kind,syllabusYear:2027})
  state.value='DRAFT'
  await load()
  open('版本管理')
  message.value='已保存为草稿，请核对答案和解析后发布'
}
async function decide(v:Version,action:string) {
  const reason=prompt('请填写本次操作的审核理由')
  if(!reason?.trim()) return
  const url=action==='retire'?'/admin/questions/'+v.questionId+'/retire':'/admin/versions/'+v.versionId+'/'+action
  await session.api(url,'POST',{reason,revision:v.revision})
  await load()
  message.value='版本状态已更新'
}
async function addPoint(){
  await session.api('/admin/points','POST',{...pointForm.value,parentId:pointForm.value.parentId||null,enabled:true})
  pointForm.value.title=pointForm.value.code=''
  await loadPoints()
  message.value='已添加'
}
async function updatePoint(p:Point,rename:boolean){
  const title=rename?prompt('修改名称',p.title):p.title
  if(!title?.trim())return
  if(!rename&&p.enabled&&!confirm('停用后相关题目将从学生题库隐藏。确定停用吗？'))return
  await session.api('/admin/points/'+p.id,'PUT',{title,enabled:rename?p.enabled:!p.enabled})
  await loadPoints()
}
async function sample(){
  const page = await session.api<Page<Version>>('/admin/versions?state=PUBLISHED&limit=100')
  const item = page.items.find(v=>topics.value.some(p=>p.id===v.content.primaryPointId))
  if (!item) throw new Error('暂无可用示例，请先录入并发布一道题')
  batch.value=undefined
  importText.value=JSON.stringify([{...item.content,stableCode:'NEW_'+crypto.randomUUID().slice(0,8)}],null,2)
}
async function preview(){
  batch.value=undefined
  const rows=JSON.parse(importText.value)
  batch.value=await session.api<Batch>('/admin/imports','POST',{schemaVersion:'1',rows})
}
async function commit(){
  await session.api('/admin/imports/'+batch.value!.id+'/commit','POST')
  batch.value=undefined
  importText.value=''
  state.value='DRAFT'
  await load()
  open('版本管理')
  message.value='批次已导入草稿'
}
</script>
<template>
  <main class="wrap study admin">
    <div class="titlebar"><h1>题库管理</h1></div>
    <nav class="tabs"><button v-for="tab in tabs" :key="tab" :disabled="busy" :aria-pressed="screen===tab" @click="open(tab)">{{ tab }}</button></nav>
    <div v-if="message||error" role="status" :class="{error}">{{ error||message }}</div>
    <fieldset :disabled="busy" class="card">
      <template v-if="screen==='版本管理'">
        <div class="inline"><select aria-label="版本状态" v-model="state" @change="run(()=>load())">
          <option value="">全部版本</option><option v-for="(v,k) in statuses" :key="k" :value="k">{{ v }}</option>
        </select><button @click="run(()=>load())">刷新</button></div>
        <p v-if="!versions.length" class="empty">暂无该状态的版本</p>
        <details v-for="v in versions" :key="v.versionId">
          <summary><span class="meta">{{ v.content.stableCode }} · v{{ v.versionNo }} · {{ statuses[v.status] }}</span> <Formula :text="v.content.stem"/></summary>
          <p>{{ v.content.exams.map(e=>exams[e]).join('、') }} · {{ points.find(p=>p.id===v.content.primaryPointId)?.title }} · 难度 {{ v.content.difficulty }}</p>
          <p v-for="o in v.content.options" :key="o.id">{{ o.id }}　<Formula :text="o.text"/></p>
          <p>参考答案　<Formula :text="v.content.expected"/></p>
          <ol><li v-for="s in v.content.steps" :key="s"><Formula :text="s"/></li></ol>
          <Formula :text="v.content.explanation"/>
          <p class="muted">来源　{{ v.content.sourceNote }}</p>
          <div class="inline">
            <button class="link" @click="edit(v.content)">基于此版编辑</button>
            <template v-if="v.status==='DRAFT'">
              <button class="primary" @click="run(()=>decide(v,'publish'))">审核发布</button>
              <button @click="run(()=>decide(v,'reject'))">退回</button>
            </template>
            <button v-if="v.status==='PUBLISHED'" @click="run(()=>decide(v,'retire'))">下架</button>
          </div>
        </details>
        <button v-if="cursor" @click="run(()=>load(true))">加载更多</button>
      </template>
      <form class="editor" v-else-if="screen==='录入题目'" @submit.prevent="run(save)">
        <p>相同业务编号将新增版本。用一对美元符号包围 LaTeX 公式。</p>
        <div class="filterrow">
          <label>业务编号<input v-model.trim="draft.stableCode" required maxlength="64"></label>
          <label>题型<select v-model="draft.kind" @change="draft.expected=''"><option v-for="(title,k) in kinds" :key="k" :value="k">{{ title }}</option></select></label>
          <label>难度<input v-model.number="draft.difficulty" required type="number" min="1" max="5"></label>
          <label>知识点<select v-model="draft.primaryPointId" required><option value="">请选择</option><option v-for="p in topics" :key="p.id" :value="p.id">{{ subjects[p.subject] }} · {{ p.title }}</option></select></label>
        </div>
        <div class="inline"><label v-for="(v,k) in exams" :key="k"><input type="checkbox" v-model="draft.exams" :value="k">{{ v }}</label></div>
        <label>题干<textarea required v-model="draft.stem"/></label><Formula v-if="draft.stem" :text="draft.stem"/>
        <template v-if="draft.kind==='SINGLE'">
          <div class="filterrow"><label v-for="o in draft.options" :key="o.id">选项 {{ o.id }}<input required v-model="o.text"></label></div>
          <label>正确选项<select required v-model="draft.expected"><option v-for="o in draft.options" :key="o.id">{{ o.id }}</option></select></label>
        </template>
        <label v-else>参考答案<input required v-model="draft.expected"></label>
        <label>推导步骤（每行一步，至少两步）<textarea required rows="4" v-model="steps"/></label>
        <label>解析要点<textarea required v-model="draft.explanation"/></label>
        <label>来源说明<input required v-model="draft.sourceNote"></label>
        <button class="primary">保存草稿 <ArrowRight/></button>
      </form>
      <template v-else-if="screen==='知识点管理'">
        <form class="filterrow" @submit.prevent="run(addPoint)">
          <label>学科<select v-model="pointForm.subject" @change="pointForm.parentId=''"><option v-for="(v,k) in subjects" :key="k" :value="k">{{ v }}</option></select></label>
          <label>所属章节<select v-model="pointForm.parentId"><option value="">创建新章节</option><option v-for="p in chapters.filter(p=>p.subject===pointForm.subject)" :value="p.id" :key="p.id">{{ p.title }}</option></select></label>
          <label>编号<input required v-model.trim="pointForm.code"></label>
          <label>名称<input required v-model.trim="pointForm.title"></label>
          <button class="primary"><Plus/>添加</button>
        </form>
        <div class="point" v-for="p in points" :key="p.id"><span>{{ p.id }} · {{ subjects[p.subject] }} / {{ points.find(c=>c.id===p.parentId)?.title || '章节' }} / {{ p.title }}</span>
          <div class="inline"><button @click="run(()=>updatePoint(p,true))">改名</button><button @click="run(()=>updatePoint(p,false))">{{ p.enabled?'停用':'启用' }}</button></div></div>
      </template>
      <div v-else class="editor">
        <label>粘贴题目 JSON 数组，每批最多 200 题<textarea v-model="importText" @input="batch=undefined" rows="12"/></label>
        <button @click="run(sample)">用已发布题目填入格式示例</button>
        <button class="primary" @click="run(preview)">预检</button>
        <template v-if="batch">
          <p>共 {{ batch.rowCount }} 题，{{ batch.errors.length }} 项错误</p>
          <p v-for="row in batch.errors" :key="row.row">第 {{ row.row }} 行 · {{ row.reason }}</p>
          <button v-if="batch.state==='VALID'" class="primary" @click="run(commit)">导入草稿</button>
        </template>
      </div>
    </fieldset>
    <p v-if="error" role="alert">{{ error }}</p>
  </main>
</template>
