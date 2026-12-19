<script setup lang="ts">
import { computed,onMounted,ref,watch } from 'vue'
import { ArrowRight,Timer,Radio,UsersRound } from '@lucide/vue'
import { useArena } from '../stores/useArena'
import { useSession } from '../stores/session'
import { exams,subjects,kinds,type Point } from '../api/bank'
import { labels,time } from '../api/duel'
import Formula from '../components/Formula.vue'
import '../styles/duel.css'

const session=useSession()
const {online,busy,loading,message,ticket,room,result,recent,practice,code,now,enter,cancel,ready,submit,finish,back,review,connect,sync}=useArena()
const exam=ref(session.me?.goal?.exam||'MATH_1'),point=ref(''),count=ref(5),invite=ref('')
const points=ref<Point[]>([]),slot=ref(1),inputs=ref<Record<number,string>>({})
const rules=computed(()=>({exam:exam.value,syllabusYear:2027,count:count.value,pointId:point.value||undefined}))
const topics=computed(()=>points.value.filter(p=>p.parentId && (exam.value!=='MATH_2'||p.subject!=='PROBABILITY_STATS')))
const accepted=computed(()=>room.value?.me.acceptedSlots||[])
const item=computed(()=>(result.value?.reviews||room.value?.items)?.[slot.value-1])
const remaining=computed(()=>Math.max(0,Date.parse(room.value?.deadlineAt||ticket.value?.expiresAt||'')-now.value))
const clock=computed(()=>time(Math.ceil(remaining.value/1000)*1000))
const editable=computed(()=>room.value?.state==='RUNNING'&&!room.value.me.finished&&!accepted.value.includes(slot.value)&&remaining.value>0)
const status=computed(()=>room.value?.state)
async function loadPoints(){
  try{ points.value=await session.api<Point[]>('/points?exam=MATH_1&year=2027') }
  catch(e){message.value=(e as Error).message}
}
onMounted(loadPoints)
watch(exam,()=>point.value='')
watch(()=>room.value?.attemptId,id=>{
  inputs.value={}
  slot.value=1
  if(id)code.value=sessionStorage.getItem('invite:'+id)||''
})
watch(status,stage=>{
  if(stage!=='INVITING' && room.value)sessionStorage.removeItem('invite:'+room.value.attemptId)
  if(stage==='RUNNING')slot.value=room.value?.items?.find(i=>!accepted.value.includes(i.slot))?.slot||1
  if(stage==='FINISHED')slot.value=1
})
async function answer(){
  const s=slot.value
  await submit(s,inputs.value[s]?.trim()||'')
  if(status.value==='RUNNING' && accepted.value.includes(s))slot.value=room.value?.items?.find(i=>!accepted.value.includes(i.slot))?.slot||s
}
async function copy(){
  try{await navigator.clipboard.writeText(code.value);message.value='邀请码已复制'}
  catch{message.value='请选中邀请码手动复制'}
}
</script>
<template>
  <main class="wrap study arena">
    <div class="titlebar">
      <h1>{{ result?'对局结果':room?'双人答题房间':'实时 PK' }}</h1>
      <span v-if="online" class="live"><Radio/>实时已连接</span>
      <button v-else @click="connect">连接中 · 重新连接</button>
    </div>
    <div v-if="message" role="status">{{ message }} <button @click="message='';sync();loadPoints()">刷新</button></div>
    <p v-if="loading" class="empty">正在恢复竞技状态…</p>
    <div v-else-if="practice" class="card"><p>请先完成当前单人练习，再进入竞技。</p><RouterLink :to="'/practice/'+practice">继续练习 <ArrowRight/></RouterLink></div>
    <section v-else-if="ticket" class="card standby">
      <h2>正在寻找对手</h2>
      <p>当前积分 {{ ticket.elo }}　匹配范围 ±{{ ticket.window }}</p>
      <p>剩余等待时间 {{ clock }}</p>
      <button :disabled="busy" @click="cancel">取消匹配</button>
    </section>
    <template v-else-if="!room">
      <div class="columns">
        <section class="card">
          <h2>匹配对手</h2>
          <p>同卷作答，先比正确题数，再比有效用时。两项相同为平局。</p>
          <div class="options"><button v-for="(label,k) in exams" :key="k" :aria-pressed="exam===k" @click="exam=k">{{ label }}</button></div>
          <div class="config">
            <label>知识点<select v-model="point"><option value="">综合 · 全部知识点</option><option v-for="p in topics" :key="p.id" :value="p.id">{{ subjects[p.subject] }} · {{ p.title }}</option></select></label>
            <label>题量<select v-model="count"><option v-for="n in 5" :key="n" :value="n">{{ n }} 题</option></select></label>
          </div>
          <div class="inline">
            <button class="primary" :disabled="busy||!online" @click="enter('queue',rules,'')">开始匹配 <ArrowRight/></button>
            <button class="link" :disabled="busy||!online" @click="enter('host',rules,'')"><UsersRound/>创建好友房间</button>
          </div>
          <p class="muted">排位成绩待结算期间，同考类暂不能再次排位。好友赛可连续参加。</p>
        </section>
        <form class="card" @submit.prevent="enter('join',rules,invite)">
          <h2>加入好友赛</h2>
          <p>输入好友发来的邀请码，按房主选择的考类和题量作答。好友赛不改变积分。</p>
          <label>邀请码<input v-model.trim="invite" maxlength="32" required autocomplete="off" placeholder="粘贴房间邀请码"></label>
          <button class="primary" :disabled="busy||!online||!invite">加入房间</button>
        </form>
      </div>
      <section class="card list">
        <h2>最近对局</h2>
        <p v-if="!recent.length" class="empty">暂无对局记录</p>
        <article v-for="r in recent" :key="r.attemptId">
          <div>{{ exams[r.exam] }} · {{ r.mode==='FRIEND'?'好友赛':'排位赛' }} <strong>{{ labels[r.result] }}</strong>
            <p class="muted">{{ new Date(r.closedAt).toLocaleString('zh-CN') }}</p></div>
          <button class="link" @click="review(r.attemptId)">回顾对局 <ArrowRight/></button>
        </article>
      </section>
    </template>
    <template v-else>
      <section v-if="status==='CANCELLED'" class="card standby">
        <h2>房间已取消</h2><p>邀请码失效、房主撤销或准备超时，本场不计分。</p><button @click="back">返回大厅</button>
      </section>
      <section v-else-if="status==='INVITING'" class="card standby">
        <h2>等待好友加入</h2>
        <p>{{ exams[room.exam] }} · {{ room.itemCount }} 题 · 剩余 {{ clock }}</p>
        <template v-if="code"><code>{{ code }}</code><button class="primary" @click="copy">复制邀请码</button></template>
        <p v-else>邀请码在原窗口中显示，也可以撤销后重新创建。</p>
        <button :disabled="busy" @click="cancel">撤销邀请</button>
      </section>
      <section v-else-if="status==='READY'" class="card standby">
        <h2>对手已加入</h2>
        <p>{{ exams[room.exam] }} · 共 {{ room.itemCount }} 题 · 准备倒计时 {{ clock }}</p>
        <strong>{{ room.opponent?.nickname }} · {{ room.opponent?.ready?'已准备':'待准备' }}</strong>
        <button class="primary" :disabled="room.me.ready||!online" @click="ready">{{ room.me.ready?'等待对手准备':'准备就绪' }}</button>
      </section>
      <template v-else>
        <section v-if="result" class="card">
          <div class="spread"><h2>{{ labels[result.me.result] }}</h2><button class="link" @click="back">返回大厅</button></div>
          <div class="scoreline">
            <div v-for="(s,i) in [result.me,result.opponent]" :key="i">
              {{ i?'对手':'我' }} · {{ s.nickname }}<strong>答对 {{ s.correct }} / {{ room.itemCount }} 题</strong>
              有效用时 {{ (s.elapsedMs/1000).toFixed(3) }} 秒
              <span v-if="s.delta!=null"> · 积分 {{ s.delta>0?'+':'' }}{{ s.delta }}</span>
            </div>
          </div>
          <p>未答满按整场时长计算。{{ room.mode==='FRIEND'?'好友赛不影响积分。':'' }}
            {{ result.projectionState==='DONE'?'结算完成。':result.projectionState==='DEAD'?'结算异常，请联系管理员重放。':'成绩已保存，等待结算。' }}
            <button v-if="result.projectionState!=='DONE'" @click="sync">刷新结算</button>
          </p>
        </section>
        <section v-else-if="status==='RUNNING'" class="card spread matchbar">
          <strong><Timer/>{{ clock }}</strong>
          <span>我 · 已答 {{ accepted.length }} / {{ room.itemCount }} 题</span>
          <span class="peer">{{ room.opponent?.nickname }} · 已答 {{ room.opponent?.answered }} / {{ room.itemCount }} 题 {{ room.opponent?.finished?'已交卷':'' }}</span>
          <button v-if="!room.me.finished" :disabled="busy" @click="finish">提前交卷</button>
          <b v-else>已交卷，等待对手</b>
        </section>
        <p v-else>正在读取结果…</p>
        <div v-if="item" class="reader">
          <article class="card">
            <div class="meta"><b>{{ kinds[item.question.kind] }}</b>第 {{ slot }} / {{ room.itemCount }} 题</div>
            <h2 class="stem"><Formula :text="item.question.stem"/></h2>
            <form @submit.prevent="answer" :key="slot">
              <fieldset :disabled="busy||!editable">
                <template v-if="item.question.kind==='SINGLE'">
                  <label class="choice" v-for="opt in item.question.options" :key="opt.id"
                     :class="{selected:(item.myValue||inputs[slot])===opt.id,right:item.feedback?.expected===opt.id}">
                    <input type="radio" :checked="(item.myValue||inputs[slot])===opt.id" name="answer" @change="inputs[slot]=opt.id">
                    <b>{{ opt.id }}</b><Formula :text="opt.text"/>
                  </label>
                </template>
                <label v-else-if="editable">你的答案<input class="answer" v-model="inputs[slot]" maxlength="80" placeholder="输入整数、小数或分数"></label>
              </fieldset>
              <button v-if="editable" class="primary" :disabled="busy||!inputs[slot]?.trim()">提交答案</button>
            </form>
            <section v-if="item.feedback" class="feedback">
              <h3 :class="item.feedback.verdict">{{ item.feedback.verdict==='CORRECT'?'回答正确':'回答错误' }}</h3>
              <p>你的答案　{{ item.myValue }}</p><p>参考答案　<Formula :text="item.feedback.expected"/></p>
              <h3>分步解析</h3><ol><li v-for="s in item.feedback.steps" :key="s"><Formula :text="s"/></li></ol>
              <div class="note"><Formula :text="item.feedback.explanation"/></div>
            </section>
            <p v-else-if="accepted.includes(slot)">本题已提交，双方交卷后公布结果。</p>
            <p v-else-if="room.me.finished">本题未作答</p>
            <div class="spread actions"><button :disabled="slot===1||busy" @click="slot--">上一题</button>
              <button :disabled="slot===room.itemCount||busy" @click="slot++">下一题</button></div>
          </article>
          <aside class="card sheet">
            <h2>答题卡</h2><p>已答 {{ accepted.length }} / {{ room.itemCount }} 题</p>
            <div><button v-for="n in room.itemCount" :key="n" :disabled="busy" @click="slot=n"
              :class="[{here:slot===n,sent:accepted.includes(n)&&!result},result?.reviews[n-1]?.feedback?.verdict]">{{ n }}</button></div>
            <p v-if="!result">提交后不能修改。断线期间计时继续。</p>
          </aside>
        </div>
      </template>
    </template>
  </main>
</template>
