<script setup lang="ts">
import {ref,computed,onMounted,watch,defineAsyncComponent} from 'vue'
import {useRouter} from 'vue-router'
import {useSession} from '../stores/session'
import {exams,type Preview,type Page,type Active} from '../api/bank'
import Formula from '../components/Formula.vue'
const StudyChart=defineAsyncComponent(()=>import('../components/StudyChart.vue'))
type Day={day:string;answered:number;correct:number;missed:number;selfReview:number}
type Point={pointId:string;title:string;attempts:number;correct:number;averageMs:number;mastery:number;weak:boolean}
type Report={points:Point[];days:Day[];pending:number}
type Review={questionId:string;stem:string;status:string;wrongCount:number;dueDay?:string;lastVerdict:string;title:string;available:boolean;stage:number}
type Suggestion={id:string;question:Preview;reason:string;evidence:{attempts:number;correct:number;dueDay?:string}}
type Rank={rank:number;nickname:string;score:number}
type Board={items:Rank[];self?:Rank;degraded:boolean;nextCursor?:string}
const tabs=['学习数据','错题本','推荐练习','排行榜']
const session=useSession(),router=useRouter()
const exam=ref(session.me?.goal?.exam||'MATH_1'),tab=ref(tabs[0])
const status=ref('ALL'),due=ref(false),period=ref('ALL'),type=ref('ELO'),span=ref(30)
const report=ref<Report>(),board=ref<Board>(),reviews=ref<Review[]>([]),suggestions=ref<Suggestion[]>([])
const busy=ref(false),error=ref(''),cursor=ref<string>(),active=ref<Active>()
const totals=computed(()=>report.value?.days.reduce((a,d)=>[a[0]+d.answered,a[1]+d.correct,a[2]+d.missed],[0,0,0])||[0,0,0])
const percent=(k:number,n:number)=>n?(100*k/n).toFixed(1)+'%':'—'
const date=(ago:number)=>new Date(Date.now()+28800000-ago*86400000).toISOString().slice(0,10)
const checkin=computed(()=>tab.value===tabs[3]&&type.value==='CHECKIN')
const blocked=computed(()=>active.value?.attemptId||active.value?.ticketId)
let seq=0
async function load(more=false){
  const current=++seq
  busy.value=true
  error.value=''
  if(!more){
    report.value=board.value=undefined
    reviews.value=[];suggestions.value=[];cursor.value=undefined
  }
  const query=more?'&cursor='+cursor.value:''
  try{
    const seat=await session.api<Active>('/active')
    if(current!==seq)return
    active.value=seat
    if(tab.value===tabs[0]){
      const data=await session.api<Report>('/me/report?exam='+exam.value+'&from='+date(span.value-1)+'&to='+date(0))
      if(current===seq)report.value=data
    }else if(tab.value===tabs[1]){
      const data=await session.api<Page<Review>>('/me/reviews?exam='+exam.value+'&status='+status.value+'&due='+due.value+query)
      if(current!==seq)return
      reviews.value.push(...data.items)
      cursor.value=data.nextCursor
    }else if(tab.value===tabs[2]){
      const data=await session.api<Suggestion[]>('/me/recommendations','POST',{exam:exam.value,syllabusYear:2027})
      if(current===seq)suggestions.value=data
    }else{
      const data=await session.api<Board>('/rankings?exam='+exam.value+'&type='+type.value+'&period='+period.value+query)
      if(current!==seq)return
      board.value={...data,items:[...(board.value?.items||[]),...data.items]}
      cursor.value=data.nextCursor
    }
  }catch(e){if(current===seq)error.value=(e as Error).message}
  finally{if(current===seq)busy.value=false}
}
onMounted(()=>load())
watch([tab,exam,span,status,due,period,type],()=>load())
async function mark(row:Review){
  busy.value=true
  try{
    await session.api('/me/reviews/'+row.questionId,'PUT',{mastered:row.status!=='MASTERED'})
    await load()
  }catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
async function practice(id:string,rec?:string){
  busy.value=true
  try{
    const a=await session.api<Active>('/practices','POST',{source:rec?'RECOMMENDED':'REVIEW',count:1,questionIds:[id],
      recommendationId:rec,filter:{exam:exam.value,syllabusYear:2027}})
    await router.push('/practice/'+a.attemptId)
  }catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
</script>
<template>
  <main class="study wrap learn">
    <div class="titlebar"><h1>学习中心</h1>
      <div class="options" v-if="!checkin"><button v-for="(v,k) in exams" :key="k" :aria-pressed="exam===k" @click="exam=k">{{v}}</button></div>
    </div>
    <div class="spread">
      <nav class="tabs"><button v-for="t in tabs" :key="t" :aria-pressed="tab===t" @click="tab=t">{{t}}</button></nav>
      <button class="link" :disabled="busy" @click="load()">刷新</button>
    </div>
    <div class="tools">
      <select v-if="tab===tabs[0]" v-model="span" aria-label="统计范围"><option v-for="n in [7,30,90,365]" :key="n" :value="n">最近 {{n}} 天</option></select>
      <template v-if="tab===tabs[1]">
        <select v-model="status" aria-label="掌握状态"><option value="ALL">全部错题</option><option value="LEARNING">复习中</option><option value="MASTERED">已掌握</option></select>
        <label><input type="checkbox" v-model="due"> 只看已到期</label>
      </template>
      <template v-if="tab===tabs[3]">
        <select v-model="type" aria-label="排行类型"><option value="ELO">ELO 积分榜</option><option value="CHECKIN">打卡榜</option></select>
        <select v-model="period" aria-label="周期"><option value="ALL">总榜</option><option value="WEEK">本周</option><option value="MONTH">本月</option></select>
      </template>
      <RouterLink v-if="blocked" :to="active?.mode||active?.ticketId?'/duel':'/practice/'+active?.attemptId">返回进行中的任务 →</RouterLink>
    </div>
    <p v-if="error" role="alert">{{error}}</p>
    <p v-if="busy" role="status">正在同步…</p>
    <template v-if="tab===tabs[0] && report">
      <p v-if="report.pending" role="status">{{report.pending}} 场尚未结算，稍后刷新查看。</p>
      <section class="card">
        <div class="metrics">
          <div>客观题作答<strong>{{totals[0]}}</strong></div><div>正确率<strong>{{percent(totals[1],totals[0])}}</strong></div>
          <div>竞技未答<strong>{{totals[2]}}</strong></div>
        </div>
        <p v-if="!report.days.length" class="empty">这个时间段还没有学习记录。完成练习并交卷后再来看看。</p>
        <template v-else>
          <StudyChart :days="report.days"/>
          <details><summary>查看每日明细</summary>
            <table><thead><tr><th>学习日</th><th>答对 / 已答</th><th>正确率</th><th>未答</th><th>自评</th></tr></thead>
            <tbody><tr v-for="d in report.days" :key="d.day"><td>{{d.day}}</td><td>{{d.correct}} / {{d.answered}}</td><td>{{percent(d.correct,d.answered)}}</td><td>{{d.missed}}</td><td>{{d.selfReview}}</td></tr></tbody></table>
          </details>
        </template>
      </section>
      <section class="card" v-if="report.points.length">
        <h2>知识点表现</h2>
        <table><thead><tr><th>知识点</th><th>答对 / 已答</th><th>正确率</th><th>平均用时</th><th>掌握度</th></tr></thead>
        <tbody><tr v-for="p in report.points" :key="p.pointId"><td>{{p.title}} <b v-if="p.weak">薄弱</b></td>
          <td>{{p.correct}} / {{p.attempts}}</td><td>{{percent(p.correct,p.attempts)}}</td><td>{{p.averageMs<1000?p.averageMs+' 毫秒':(p.averageMs/1000).toFixed(1)+' 秒'}}</td>
          <td>{{percent(p.mastery,1)}}<progress :value="p.mastery" max="1"/></td></tr></tbody></table>
        <p class="muted">仅统计已交卷的客观作答。用时从开场或上一次提交算起，含离线等待。掌握度按（答对数 + 1）÷（已答数 + 2）估计。</p>
      </section>
    </template>
    <section v-else-if="tab===tabs[1]" class="card list">
      <article v-for="r in reviews" :key="r.questionId">
        <div><div class="meta"><b>{{r.status==='MASTERED'?'已掌握':'复习中'}}</b>{{r.title}} · {{r.lastVerdict==='MISSED'?'上次未答':'上次答错'}} · 累计 {{r.wrongCount}} 次</div>
          <Formula :text="r.stem"/><p class="muted" v-if="r.dueDay">下次复习 {{r.dueDay}} · 第 {{r.stage+1}} 轮</p></div>
        <div class="inline"><button class="link" :disabled="busy" @click="mark(r)">{{r.status==='MASTERED'?'撤回掌握':'标记掌握'}}</button>
          <button class="primary" :disabled="busy||!!blocked||!r.available" @click="practice(r.questionId)">{{r.available?'重练':'已下架'}}</button></div>
      </article>
      <p class="empty" v-if="!reviews.length&&!busy&&!error">当前筛选范围内没有错题。</p>
    </section>
    <section v-else-if="tab===tabs[2]" class="card list">
      <article v-for="s in suggestions" :key="s.id">
        <div><div class="meta"><b>{{s.reason}}</b>{{s.evidence.attempts?'该考点累计答对 '+s.evidence.correct+' / '+s.evidence.attempts+' 题':'该考点暂无作答记录'}} {{s.evidence.dueDay||''}}</div>
          <Formula :text="s.question.current.stem"/></div>
        <button class="primary" :disabled="busy||!!blocked" @click="practice(s.question.questionId,s.id)">开始练习</button>
      </article>
      <p class="empty" v-if="!suggestions.length&&!busy&&!error">暂时没有新的推荐题，可前往题库自由练习。</p>
    </section>
    <section v-else-if="tab===tabs[3]&&board" class="card">
      <h2>{{board.self?'我的排名 · 第 '+board.self.rank+' 名':'暂未上榜'}}</h2>
      <p class="muted">{{checkin?'按签到天数排名，所有考类共榜。':period==='ALL'?'按已结算排位的当前积分排名。':'按本周期的排位净增分排名。'}} {{board.degraded?'缓存不可用，已从数据库读取。':''}}</p>
      <table><thead><tr><th>名次</th><th>昵称</th><th>{{checkin?'天数':period==='ALL'?'积分':'净增分'}}</th></tr></thead>
        <tbody><tr v-for="row in board.items" :key="row.rank" :class="{mine:row.rank===board.self?.rank}"><td>{{row.rank}}</td><td>{{row.nickname}}</td><td>{{row.score}}</td></tr></tbody>
      </table>
      <p v-if="!board.items.length" class="empty">当前榜单还没有记录。</p>
    </section>
    <button class="link" v-if="cursor" :disabled="busy" @click="load(true)">加载更多</button>
  </main>
</template>
<style scoped>
.learn .spread{margin:24px 0 16px}
.learn .tabs{margin:0;flex-wrap:wrap}
.tools,.metrics{display:flex;align-items:center;gap:18px;flex-wrap:wrap}
.tools select{width:auto}
.metrics{justify-content:space-around;color:var(--muted);padding-bottom:15px}
.metrics strong{display:block;color:#12366f;font-size:30px;font-variant-numeric:tabular-nums}
table{width:100%;border-collapse:collapse;margin:16px 0;text-align:left}
td,th{border-bottom:1px solid #e5eaf2;padding:15px 6px;overflow-wrap:anywhere}
th{color:var(--muted);font-size:14px}
.mine{background:#eaf3ff;color:#1458bf}
td b{color:#a24300}
progress{display:block;width:min(115px,100%);accent-color:#147e62}
.learn .muted{display:block;margin-top:12px}
@media(max-width:760px){
 .learn .tabs{width:100%}
 .metrics{gap:5px;font-size:13px}
 .metrics strong{font-size:21px}
 td,th{font-size:12px;padding:12px 3px}
 progress{max-width:42px}
 .learn .card{padding:13px}
 .learn .list .inline{flex-wrap:wrap}
}
</style>
