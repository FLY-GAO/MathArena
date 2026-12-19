import {chromium} from 'playwright-core'
import {account} from '../bank.mjs'
import {mkdir} from 'node:fs/promises'
import assert from 'node:assert/strict'
const browser=await chromium.launch({channel:process.env.MA_BROWSER||'msedge',headless:true})
const errors=[],events=[]
const prompt=(p,t)=>p.getByText(t,{exact:true}).first().waitFor()
const button=(p,name)=>p.getByRole('button',{name,exact:true}).first()
const click=(p,t)=>button(p,t).click()
async function login(width,name){
  const {login,password,call}=await account()
  await call('/me/profile','PUT',{nickname:name})
  const context=await browser.newContext({viewport:{width,height:870}})
  const p=await context.newPage()
  await p.addInitScript(()=>{
    const Native=window.WebSocket
    window.WebSocket=class extends Native {
      constructor(url,protocol){super(url,protocol);window.currentDuelSocket=this}
    }
  })
  p.setDefaultTimeout(12000)
  p.on('pageerror',e=>errors.push(e.message))
  p.on('websocket',ws=>ws.on('framereceived',({payload})=>{
    const frame=JSON.parse(payload)
    events.push(frame.type)
    if(/"(correct|verdict|expected|steps|answer|myValue|explanation|feedback)":/.test(payload))errors.push('private data on WS')
  }))
  await p.goto('http://127.0.0.1:18089/login')
  await p.getByLabel('账号',{exact:true}).fill(login)
  await p.getByLabel('密码',{exact:true}).fill(password)
  await click(p,'登录')
  await p.getByRole('link',{name:'实时 PK'}).click()
  await prompt(p,'实时已连接')
  return p
}
async function shot(p,name){
  assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'overflow '+name)
  await p.screenshot({path:'test-results/'+name+'.png',fullPage:true})
}
async function ready(a,b){
  await Promise.all([a,b].map(p=>button(p,'准备就绪').waitFor()))
  await Promise.all([a,b].map(p=>click(p,'准备就绪')))
  await Promise.all([a,b].map(p=>p.locator('.stem .katex').first().waitFor()))
  assert.equal(await a.locator('.stem').textContent(),await b.locator('.stem').textContent())
}
async function submit(p){
  if(await p.locator('.answer').count())await p.locator('.answer').fill('1/2')
  else await p.locator('.choice').first().click()
  await click(p,'提交答案')
  await prompt(p,'我 · 已答 1 / 5 题')
}
async function finish(p){
  p.once('dialog',d=>d.accept())
  await click(p,'提前交卷')
}
let a,b
try{
  await mkdir('test-results',{recursive:true})
  a=await login(1440,'小林')
  b=await login(360,'小周')
  assert.notEqual(a.context(),b.context())
  await shot(a,'arena')
  await shot(b,'arena-mobile')
  for(const p of [a,b]){
    await click(p,'数学三')
    await p.locator('.config select').first().selectOption('11')
    await click(p,'开始匹配')
  }
  await ready(a,b)
  await shot(a,'ranked')
  await shot(b,'ranked-mobile')
  const sent=[]
  await a.route('**/items/*/answers',async route=>{
    sent.push(route.request().headers()['idempotency-key'])
    if(sent.length===1){
      const committed=await route.fetch()
      assert.equal(committed.status(),200)
      await route.abort('connectionreset')
    }else await route.continue()
  })
  await submit(a)
  await a.waitForFunction(()=>document.querySelector('.matchbar')?.innerText.includes('已答 1'))
  for(let n=0;n<50&&sent.length<2;n++)await a.waitForTimeout(100)
  assert.equal(sent.length,2)
  assert.ok(sent[0]&&sent[0]===sent[1])
  console.log('PASS browser lost successful HTTP response and retried with identical key')
  await b.locator('.peer').filter({hasText:'已答 1 / 5 题'}).waitFor()
  await a.context().setOffline(true)
  await submit(b)
  await a.context().setOffline(false)
  await a.reload()
  await prompt(a,'实时已连接')
  await prompt(a,'我 · 已答 1 / 5 题')
  await a.locator('.peer').filter({hasText:'已答 1 / 5 题'}).waitFor()
  await finish(a)
  await prompt(a,'已交卷，等待对手')
  assert.equal(await a.locator('.feedback').count(),0)
  await finish(b)
  for(const p of [a,b]){
    await prompt(p,'对局结果')
    await prompt(p,'分步解析')
    await shot(p,p===a?'duel-result':'duel-result-mobile')
    await click(p,'返回大厅')
  }
  console.log('PASS Edge 2 contexts, ranked MATH_3 point 11, same question, offline/reload, progress, finish, review')
  await a.setViewportSize({width:768,height:860})
  await b.setViewportSize({width:390,height:860})
  await click(a,'创建好友房间')
  const code=await a.locator('code').innerText()
  await b.getByLabel('邀请码',{exact:true}).fill(code)
  await click(b,'加入房间')
  await ready(a,b)
  await shot(a,'friend-tablet')
  await shot(b,'friend-mobile')
  // 通过浏览器测试上下文关闭真实连接，原页面应自行重连。
  const before=events.filter(x=>x==='AUTH_OK').length
  await a.evaluate(()=>window.currentDuelSocket.close())
  for(let i=0;i<80&&events.filter(x=>x==='AUTH_OK').length===before;i++)await a.waitForTimeout(100)
  assert.ok(events.filter(x=>x==='AUTH_OK').length>before)
  await prompt(a,'实时已连接')
  await prompt(a,'我 · 已答 0 / 5 题')
  console.log('PASS auto reconnect without page refresh')
  await Promise.all([finish(a),finish(b)])
  for(const p of [a,b])await prompt(p,'平局')
  assert.ok(events.includes('TICKET_CHANGED')&&events.includes('STARTED')&&events.includes('PROGRESS')&&events.includes('FINISHED'))
  assert.deepEqual(errors,[])
  console.log('PASS invitation, simultaneous empty draw, WS privacy, responsive 1440/768/390/360', [...new Set(events)])
}catch(e){
  for(const p of [a,b])if(p)console.log('phase',await p.locator('h1').innerText(),await p.locator('[role=status]').allTextContents())
  console.log('events',events.slice(-12),errors)
  throw e
}finally{await browser.close()}
