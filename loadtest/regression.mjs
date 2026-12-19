// 在正常应用镜像上运行真实依赖测试，包含断网、重启与消息重放，和性能采样串行执行。
import {execFileSync,spawnSync} from 'node:child_process'
import {appendFileSync,existsSync,mkdirSync} from 'node:fs'
import assert from 'node:assert/strict'
process.env.MA_PHASE_B_TEST='1'
const mixed=process.argv[2]==='--c21-mixed'
const drain=process.argv[2]==='--c2-drain'||mixed
const short=process.argv[2]==='--c21-short'
const c21=short||mixed||process.argv[2]==='--c21-base'
const adaptive=process.argv[2]==='--c23-smart'
const c23=adaptive||process.argv[2]==='--c23-base'
const pack=adaptive||process.argv[2]==='--c22-pack'
const c22=pack||['--c22-base','--c22-ack'].includes(process.argv[2])
const control=['--c2-base','--c21-base','--c22-base','--c23-base'].includes(process.argv[2])
const c2=process.argv[2]==='--c2'||drain||control||c21||c22
if(c2){
    process.env.MA_C2_TEST='1'
    process.env.MA_C2_POOL=mixed?'16':'12'
    const {stageCandidate}=await import('./c2-regression.mjs')
    stageCandidate(drain,control,short,pack,adaptive)
}
const {compose,testProject}=await import('../scripts/test-project.mjs')
assert.equal(testProject,c2?'matharena-perf-c2-regress':'matharena-perf-regress')
const dc=(...args)=>execFileSync('docker',[...compose,...args],
    {encoding:'utf8',windowsHide:true,timeout:240000,maxBuffer:8*1024*1024})
const config=JSON.parse(dc('config','--format','json'))
assert.equal(config.name,testProject)
if(c2)assert.equal(String(config.services.app.environment.SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE),process.env.MA_C2_POOL)
assert.equal(config.services.mysql.environment.MYSQL_DATABASE,'matharena_test')
assert.equal(config.services.rabbit.environment.RABBITMQ_DEFAULT_VHOST,'/matharena-test')
assert.ok(Object.values(config.volumes).every(v=>!v.external&&v.name.startsWith(testProject+'_')))
assert.equal(String(config.services.web.ports[0].published),'18089')
assert.equal(config.services.web.ports[0].host_ip,'127.0.0.1')
const dir=c23?'loadtest/results/phase-c23':c22?'loadtest/results/phase-c22':c21?'loadtest/results/phase-c21':c2?'loadtest/results/phase-c2':'loadtest/results/phase-b'
mkdirSync(dir,{recursive:true})
const log=dir+'/regression-'+Date.now()+'.txt'
assert.ok(!existsSync(log))
const save=s=>{ console.log(s); appendFileSync(log,s+'\n') }
try{
    if(pack){
        const built=spawnSync('docker',[...compose,'--progress','plain','build','app'],
            {encoding:'utf8',windowsHide:true,timeout:240000,maxBuffer:8*1024*1024})
        const messages=(built.stdout+'\n'+built.stderr).split(/\r?\n/)
        save(messages.filter(s=>/Tests run:|BUILD SUCCESS|ClaimPairTest|\[ERROR\]/.test(s)).slice(-30).join('\n'))
        assert.equal(built.status,0)
    }
    dc('up','--build','--wait','-d')
    save('UTC '+new Date().toISOString()+' '+testProject)
    if(c2)save('variant '+(control?'base':adaptive?'smart':pack?'pack':c22?'ack':short?'short':mixed?'mixed':drain?'drain':'skip')+' pool='+process.env.MA_C2_POOL)
    save(dc('images','-q','app').trim())
    if(c2&&!control&&!short)await (await import('./c2-regression.mjs')).race(compose,save,pack)
    const scripts=c21||c23?(short?['browser/races.mjs']:['browser/races.mjs','browser/settlement.mjs']):
      c2?['browser/settlement.mjs']:['identity.mjs','browser/races.mjs','browser/settlement.mjs','bank.mjs']
    for(const script of scripts){
        save('node scripts/'+script)
        let out
        try{
            out=execFileSync(process.execPath,['scripts/'+script],{encoding:'utf8',timeout:360000,windowsHide:true})
        }catch(error){
            save(String(error.stdout??'').split(/\r?\n/).filter(line=>line.startsWith('PASS')).join('\n'))
            if(c23){
                const stack=String(error.stderr??'').split(/\r?\n/)
                save(stack.flatMap(line=>line.match(/(?:races|settlement|bank)\.mjs:\d+(?::\d+)?/g)??[]).join(' '))
            }
            save('exit '+(error.status??'interrupted'))
            throw error
        }
        save(out.split(/\r?\n/).filter(line=>line.startsWith('PASS')).join('\n'))
        save('exit 0')
    }
}finally{dc('stop')}
