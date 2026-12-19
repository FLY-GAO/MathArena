import {execFileSync} from 'node:child_process'
import {cpSync,mkdtempSync,readFileSync,readdirSync} from 'node:fs'
import {createHash} from 'node:crypto'
import {resolve} from 'node:path'
import assert from 'node:assert/strict'

// 在独立构建目录还原原始源码。无论当前工作树是否为 Git 仓库，都不修改 backend。
export function source(label){
  const patches=[]
  const original=label.startsWith('before')
  const phaseA=original||/^(after|bbase|bcontrol)/.test(label)
  const sql=phaseA||/^b(sql|pool)/.test(label)
  if(sql)patches.push('phase-sql')
  if(phaseA)patches.push('phase-a')
  if(original)patches.push('baseline')
  const context=patches.length?mkdtempSync('.perf-source-'):'backend'
  if(patches.length){
    for(const f of ['pom.xml','.dockerignore','src'])cpSync('backend/'+f,context+'/'+f,{recursive:true})
    for(const file of patches)execFileSync('git',['-c','core.autocrlf=false','apply',resolve('loadtest/'+file+'.patch')],
      {cwd:context,windowsHide:true,env:{...process.env,GIT_CEILING_DIRECTORIES:resolve('.')}})
  }
  const hash=createHash('sha256')
  for(const f of readdirSync(context+'/src',{recursive:true}).sort().filter(s=>/\.(java|sql|lua|yml)$/.test(s)))
    hash.update(f.replaceAll('\\','/')).update(readFileSync(context+'/src/'+f))
  const sha=hash.digest('hex')
  if(sql)assert.equal(sha,original?'eb3424417afd88e021c835f1d400a8b801f94cbacfaac1e8fca584e1b8dc341e':
    phaseA?'2967de0af2ca329d2a4260aa3124a5732a7d9891d309db8b6bbbe8bd82ee2c08':
    '9532dc618e8ada5efa083ed00438160e0ff954d1724ae54b6048f46738596cc0','baseline source changed')
  return {context,sha}
}
