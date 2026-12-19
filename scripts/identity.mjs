// 仅用于独立测试项目。测试凭据只保存在进程内。
import assert from 'node:assert/strict'
import { randomBytes } from 'node:crypto'
import { spawnSync } from 'node:child_process'
import { setTimeout as wait } from 'node:timers/promises'

const origin = 'http://127.0.0.1:18089'
import {compose,testProject} from './test-project.mjs'
const random = () => randomBytes(12).toString('hex')
const user = () => ({login:'qa_'+random(),password:random()})
const a = user(), b = user(), admin = user()
const profile = { ...a, nickname: '考研数学甲' }

function docker(args, input) {
  const r = spawnSync('docker', [...compose, ...args], {input, encoding:'utf8', timeout:120000})
  assert.equal(r.status, 0, 'Docker verification command failed: ' + args[0])
  return r.stdout
}
const project = JSON.parse(docker(['config','--format','json']))
assert.equal(project.name,testProject)
assert.equal(project.services.app.environment.MA_DATABASE, 'matharena_test')
assert.equal(project.services.app.environment.MA_ACCESS_SECONDS, '10')
assert.equal(String(project.services.web.ports[0].published),'18089')
assert.match(docker(['ps','--status','running','--services']), /web/)
const ready = await (await fetch(origin+'/health/ready')).json()
assert.deepEqual(ready,{status:'READY',mysql:'UP',redis:'UP',rabbit:'UP'})

async function send(path, method='GET', {body, token, cookie, source=origin}={}) {
  const headers = { Origin:source }
  if (token) headers.Authorization = 'Bearer '+token
  if (cookie) headers.Cookie = cookie
  if (body) headers['Content-Type'] = 'application/json'
  const response = await fetch(origin+'/api/v1'+path,{method,headers,body:JSON.stringify(body),signal:AbortSignal.timeout(15000)})
  const json = await response.json()
  const set = response.headers.get('set-cookie')
  return {path,status:response.status,code:json.code,data:json.data,cookie:set?.split(';')[0],set}
}
function expect(r,status=200) {
  assert.equal(r.status,status,r.path+' received '+r.status+' '+r.code)
  if (status===200) assert.equal(r.code,'OK')
  return r
}
const post = (path,body) => send(path,'POST',{body})
expect(await post('/auth/register',profile))
expect(await post('/auth/register',profile),409)
expect(await post('/auth/register',{...b,nickname:'拒绝角色注入',role:'ADMIN'}),400)
expect(await post('/auth/register',{...b,nickname:'考研数学乙'}))
expect(await post('/auth/login',{...a,password:random()}),401)
expect(await send('/me'),401)
const session = expect(await post('/auth/login',a))
assert.match(session.set,/HttpOnly/i)
assert.match(session.set,/SameSite=Strict/i)
assert.equal(session.data.role,'STUDENT')
const token = session.data.accessToken
assert.equal(expect(await send('/me','GET',{token})).data.nickname,profile.nickname)
expect(await send('/admin/overview','GET',{token}),403)
expect(await send('/auth/refresh','POST',{cookie:session.cookie,source:'https://invalid.example'}),403)
console.log('PASS registration, login, role and origin checks')

const goal={exam:'MATH_2',targetScore:137,dailyCount:30,examDay:'2028-12-22'}
const save=expect(await send('/me/settings','PUT',{token,body:{nickname:'高数同学',goal}}))
assert.deepEqual(save.data.goal,goal)
expect(await send('/me/goal','PUT',{token,body:{...goal,targetScore:151}}),400)
const results=await Promise.all(Array.from({length:8},()=>send('/me/checkins','POST',{token})))
for (const result of results) assert.equal(expect(result).data.streak,1)
const day=results[0].data.studyDay
const dates=expect(await send('/me/checkins?from='+day+'&to='+day,'GET',{token}))
assert.deepEqual(dates.data,[{studyDay:day,streak:1}])
const second=expect(await post('/auth/login',b))
const other=expect(await send('/me','GET',{token:second.data.accessToken})).data
assert.equal(other.nickname,'考研数学乙')
assert.equal(other.checkedToday,false)
console.log('PASS goal, two students, concurrent check-in and calendar')

const refresh=cookie=>send('/auth/refresh','POST',{cookie})
const race=await Promise.all(Array.from({length:8},()=>refresh(session.cookie)))
assert.equal(race.filter(r=>r.status===200).length,1)
assert.equal(race.filter(r=>r.status===401).length,7)
const next=race.find(r=>r.status===200)
expect(await refresh(session.cookie),401)
expect(await send('/me','GET',{token:next.data.accessToken}))
console.log('PASS refresh race 1 of 8, rejected stale cookie')
await wait(11000)
assert.equal(expect(await send('/me','GET',{token:next.data.accessToken}),401).code,'ACCESS_EXPIRED')
const restored=expect(await refresh(next.cookie))
const fresh=restored.data.accessToken
assert.deepEqual(expect(await send('/me','GET',{token:fresh})).data.goal, goal)
const logout=expect(await send('/auth/logout','POST',{cookie:restored.cookie}))
assert.match(logout.set,/Max-Age=0/i)
expect(await send('/me','GET',{token:fresh}),401)
expect(await refresh(restored.cookie),401)
console.log('PASS access expiry, rotation, logout and immediate revocation')

docker(['exec','-T','app','java','-jar','app.jar','--server.port=0','--ma.bootstrap-admin=true'],
  [admin.login,admin.password,''].join('\n'))
const privileged=expect(await post('/auth/login',admin))
assert.equal(privileged.data.role,'ADMIN')
assert.ok(expect(await send('/admin/overview','GET',{token:privileged.data.accessToken})).data.students>=2)
expect(await send('/me/checkins','POST',{token:privileged.data.accessToken}),403)
expect(await send('/auth/logout','POST',{cookie:privileged.cookie}))
console.log('PASS administrator creation, overview and student-only guard')

if (process.argv.includes('--restart')) {
  // 只重启测试项目，验证此前发出的 refresh 能跨进程更新，迁移不会重复执行。
  const before = expect(await post('/auth/login', a))
  docker(['restart','app'])
  let up = false
  for (let attempt = 0; attempt < 45 && !up; attempt++) {
    await wait(1000)
    try {
      const res = await fetch(origin+'/health/ready', {signal:AbortSignal.timeout(3000)})
      up = res.ok && (await res.json()).status==='READY'
    } catch { /* 等待服务就绪 */ }
  }
  assert.ok(up, 'app restart timeout')
  const after = expect(await refresh(before.cookie))
  const me = expect(await send('/me','GET',{token:after.data.accessToken})).data
  assert.deepEqual(me.goal,goal)
  assert.equal(me.nickname,'高数同学')
  assert.equal(me.streak,1)
  expect(await send('/auth/logout','POST',{cookie:after.cookie}))
  console.log('PASS application restart, persistent signing key, session, streak and goal')
}
