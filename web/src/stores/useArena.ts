import { onMounted,onUnmounted,ref } from 'vue'
import { useSession } from './session'
import type { Active } from '../api/bank'
import type { Ticket,Room,Result,Recent,Rule } from '../api/duel'

export function useArena(){
  const session=useSession()
  const online=ref(false), busy=ref(false), loading=ref(true), message=ref('')
  const ticket=ref<Ticket>(),room=ref<Room>(),result=ref<Result>(),recent=ref<Recent[]>([])
  const practice=ref(''),code=ref(''),now=ref(Date.now())
  let socket:WebSocket|undefined, disposed=false, replaced=false, retry=0, heartbeat=0, poll=0, clock=0
  let offset=0, lastFrame=0, generation=0, syncing=false, again=false, connecting=false
  const attempts=new Map<string,{value:string;key:ReturnType<typeof crypto.randomUUID>}>()
  function send(type:string,payload:object={},resource:object={}){
    if(socket?.readyState===WebSocket.OPEN)
      socket.send(JSON.stringify({v:1,type,requestId:crypto.randomUUID(),payload,...resource}))
  }
  function subscribe(){
    if(!online.value)return
    if(room.value)send('SUBSCRIBE',{lastRevision:room.value.revision},{attemptId:room.value.attemptId})
    else if(ticket.value)send('SUBSCRIBE',{lastRevision:ticket.value.revision},{ticketId:ticket.value.ticketId})
  }
  function retrySocket(){
    if(!disposed&&!replaced)retry=window.setTimeout(connect,1500)
  }
  async function connect(){
    clearTimeout(retry)
    if(disposed || connecting || socket && socket.readyState<2)return
    connecting=true
    replaced=false
    try{
      const {ticket:pass}=await session.api<{ticket:string}>('/ws-tickets','POST')
      if(disposed)return
      const ws=new WebSocket((location.protocol==='https:'?'wss://':'ws://')+location.host+'/ws','ma.v1')
      socket=ws
      ws.onopen=()=>{if(socket===ws)send('AUTH',{ticket:pass})}
      ws.onclose=e=>{
        if(socket!==ws)return
        online.value=false
        replaced=e.code===4009
        if(replaced)message.value='另一个窗口已连接，可点击重新连接接管'
        retrySocket()
      }
      ws.onmessage=e=>{
        if(socket!==ws || disposed)return
        const frame=JSON.parse(e.data)
        lastFrame=Date.now()
        if(frame.type==='PONG'){
          const latency=Date.now()-Number(frame.payload.echo)
          if(latency>=0 && latency<2000)offset=Date.parse(frame.serverTime)+latency/2-Date.now()
        }else if(frame.type==='AUTH_OK'){
          online.value=true
          subscribe()
          void sync()
        }else if(frame.type==='ERROR'){
          message.value=frame.payload.message
          void sync()
        }else if(frame.type==='TICKET_CHANGED'){
          if(frame.ticketId===ticket.value?.ticketId && frame.payload.state==='MATCHED')void sync()
        }else if(frame.attemptId && frame.attemptId===room.value?.attemptId && frame.revision>room.value!.revision){
          const current=room.value!
          if(frame.revision===current.revision+1 && frame.payload.state===current.state && frame.payload.state==='RUNNING')
            room.value={...current,...frame.payload}
          else void sync()
        }
      }
    }catch{retrySocket()}finally{connecting=false}
  }
  async function loadRoom(id:string,g:number){
    const r=await session.api<Room>('/attempts/'+id)
    if(disposed||g!==generation||room.value?.attemptId===id&&room.value.revision>r.revision)return
    const entered=room.value?.attemptId!==id
    offset=Date.parse(r.serverTime)-Date.now()
    now.value=Date.now()+offset
    room.value=r
    ticket.value=undefined
    if(entered)subscribe()
    if(r.state==='FINISHED'&&result.value?.projectionState!=='DONE'){
      const data=await session.api<Result>('/attempts/'+id+'/result')
      if(g===generation)result.value=data
    }
  }
  async function sync(){
    if(syncing){again=true;return}
    syncing=true
    const g=generation
    try {
      if(room.value) return await loadRoom(room.value.attemptId,g)
      const a=await session.api<Active>('/active')
      if(g!==generation)return
      practice.value=''
      if(a.mode==='DUEL' && a.attemptId)return await loadRoom(a.attemptId,g)
      if(a.attemptId)practice.value=a.attemptId
      if(a.ticketId || ticket.value){
        const t=await session.api<Ticket>('/tickets/'+(a.ticketId||ticket.value!.ticketId))
        if(g!==generation)return
        if(t.attemptId)return await loadRoom(t.attemptId,g)
        if(['QUEUED','RESERVING'].includes(t.state)){
          const first=!ticket.value
          ticket.value=t
          if(first)subscribe()
          return
        }
        ticket.value=undefined
        if(t.state==='EXPIRED')message.value='匹配超时，请重新选择范围'
        if(t.state==='FAILED')message.value='当前题量不足，请重新选择范围'
      }
      recent.value=await session.api<Recent[]>('/duels/recent')
    }catch(e){message.value=(e as Error).message}
    finally{
      loading.value=false
      syncing=false
      if(again&&!disposed){again=false;void sync()}
    }
  }
  async function run(task:()=>Promise<void>){
    if(busy.value)return
    busy.value=true
    message.value=''
    try{await task()}catch(e){message.value=(e as Error).message}
    finally{busy.value=false; await sync()}
  }
  function enter(action:'queue'|'host'|'join',rule:Rule,invite:string){
    return run(async()=>{
      if(action==='queue')ticket.value=await session.api<Ticket>('/tickets','POST',rule)
      else if(action==='host'){
        const invitation=await session.api<{code:string;attemptId:string}>('/invitations','POST',rule)
        code.value=invitation.code
        sessionStorage.setItem('invite:'+invitation.attemptId,invitation.code)
      }else await session.api('/invitations/join','POST',{code:invite.trim()})
    })
  }
  function cancel(){
    return run(async()=>{
      if(ticket.value){
        await session.api('/tickets/'+ticket.value.ticketId,'DELETE')
        ticket.value=undefined
      }else if(room.value)await session.api('/invitations/'+room.value.attemptId,'DELETE')
    })
  }
  function ready(){ if(room.value)send('READY',{},{attemptId:room.value.attemptId}) }
  function submit(slot:number,value:string){
    if(!room.value)return
    const path='/attempts/'+room.value.attemptId+'/items/'+slot+'/answers'
    const prev=attempts.get(path)
    const key=prev?.value===value?prev.key:crypto.randomUUID()
    attempts.set(path,{value,key})
    return run(async()=>{
      try{await session.api(path,'POST',{value},key)}
      catch(e){
        // 连接中断可能发生在数据库提交之后，只用同一把键重发。
        if(e && typeof e==='object' && 'status' in e)throw e
        await session.api(path,'POST',{value},key)
      }
    })
  }
  function finish(){
    if(!room.value||!confirm('交卷后不能再作答。未答满按整场时间计算，确认交卷？'))return
    return run(async()=>{await session.api('/attempts/'+room.value!.attemptId+'/finish','POST')})
  }
  function back(){
    generation++
    attempts.clear()
    room.value=result.value=ticket.value=undefined
    code.value=message.value=''
    void sync()
  }
  function review(id:string){return run(()=>loadRoom(id,++generation))}
  onMounted(()=>{
    void connect()
    void sync()
    clock=window.setInterval(()=>{now.value=Date.now()+offset},250)
    heartbeat=window.setInterval(()=>{
      if(online.value && Date.now()-lastFrame>30000)socket?.close()
      else if(online.value)send('PING',{echo:Date.now()})
    },10000)
    poll=window.setInterval(()=>{
      if(ticket.value || room.value && !['DONE','DEAD'].includes(result.value?.projectionState||'') && room.value.state!=='CANCELLED')void sync()
    },3500)
  })
  onUnmounted(()=>{
    disposed=true
    clearTimeout(retry)
    for(const timer of [clock,heartbeat,poll])clearInterval(timer)
    socket?.close()
  })
  return {online,busy,loading,message,ticket,room,result,recent,practice,code,now,enter,cancel,ready,submit,finish,back,review,sync,connect}
}
