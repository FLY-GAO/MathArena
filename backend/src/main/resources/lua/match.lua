-- KEYS 等待时间、积分、有效期、票号对应的用户、用户对应的票号、预留租约。
local wait,elo,expiry,users,tickets,lease=unpack(KEYS)
local op,id=ARGV[1],ARGV[2]
local function drop(t)
  local u=redis.call('HGET',users,t)
  if u and redis.call('HGET',tickets,u)==t then redis.call('HDEL',tickets,u) end
  redis.call('HDEL',users,t)
  for _,k in ipairs({wait,elo,expiry}) do redis.call('ZREM',k,t) end
end
if op=='cancel' then drop(id) return {} end
if op=='put' then
  local user=ARGV[3]
  local old=redis.call('HGET',tickets,user)
  if old and old~=id then
    if #old>#id or (#old==#id and old>id) then return {} end
    drop(old)
  end
  redis.call('HSET',tickets,user,id)
  redis.call('HSET',users,id,user)
  redis.call('ZADD',wait,ARGV[4],id)
  redis.call('ZADD',elo,ARGV[5],id)
  redis.call('ZADD',expiry,ARGV[6],id)
  for i=1,5 do redis.call('EXPIRE',KEYS[i],150) end
  return {}
end
local now=tonumber(ARGV[3])
for _,t in ipairs(redis.call('ZRANGEBYSCORE',expiry,'-inf',now,'LIMIT',0,64)) do drop(t) end
local function window(t)
  local since=redis.call('ZSCORE',wait,t)
  if not since then return -1 end
  return math.min(400,80+40*math.floor(math.max(0,now-tonumber(since))/10000))
end
local batch=redis.call('ZRANGE',wait,0,31)
local size=redis.call('ZCARD',wait)
if size>32 then
  local offset=32+(math.floor(now/500)%math.ceil((size-32)/32))*32
  for _,t in ipairs(redis.call('ZRANGE',wait,offset,offset+31)) do table.insert(batch,t) end
end
for _,a in ipairs(batch) do
  local base=tonumber(redis.call('ZSCORE',elo,a))
  local w=window(a)
  local target,dist,oldest=nil,401,math.huge
  if base then
    local options=redis.call('ZRANGEBYSCORE',elo,base-w,base+w,'WITHSCORES','LIMIT',0,128)
    for i=1,#options,2 do
      local b=options[i]
      local diff=math.abs(base-tonumber(options[i+1]))
      local time=tonumber(redis.call('ZSCORE',wait,b))
      if a~=b and time and diff<=window(b) and (diff<dist or (diff==dist and time<oldest)) then
        target,dist,oldest=b,diff,time
      end
    end
  end
  if target then
    drop(a)
    drop(target)
    redis.call('SET',lease,a..','..target,'EX',10)
    return {a,target}
  end
end
return {}
