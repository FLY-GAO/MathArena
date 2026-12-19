package cn.matharena.matching;

import cn.matharena.bank.Bank;
import cn.matharena.duel.*;
import cn.matharena.shared.Api.Failure;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.matharena.duel.Duel.*;

@Service
public class Matching {
    private final QueueIndex queue;
    private final JdbcTemplate db;
    private final RoomRepository rooms;
    private final RoomService service;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;
    private long cursor;
    private static final int WORKERS=4;
    private final ThreadPoolExecutor pairing=new ThreadPoolExecutor(WORKERS,WORKERS,0,TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(WORKERS),new ThreadPoolExecutor.AbortPolicy());

    @jakarta.annotation.PreDestroy
    void close() { pairing.shutdown(); }

    Matching(QueueIndex queue,JdbcTemplate db,RoomRepository rooms,RoomService service,
             TransactionTemplate tx,ApplicationEventPublisher events) {
        this.queue=queue; this.db=db; this.rooms=rooms; this.service=service; this.tx=tx; this.events=events;
    }
    record Ticket(long id,long user,Rule rule,int elo,String state,Instant queued,Instant expires,
                  String lease,Instant until,String room,long revision) {}
    public static int window(long millis) { return (int)Math.min(400,80+40*Math.max(0,millis/10000)); }
    private List<Ticket> select(String clause,Object... args) {
        return db.query("SELECT * FROM match_ticket WHERE "+clause,(r,i)->new Ticket(
                r.getLong("id"),r.getLong("user_id"),new Rule(r.getString("exam"),2027,r.getString("point_id"),r.getInt("item_count")),
                r.getInt("elo"),r.getString("state"),r.getTimestamp("queued_at").toInstant(),r.getTimestamp("expires_at").toInstant(),
                r.getString("lease_id"),r.getTimestamp("lease_until")==null?null:r.getTimestamp("lease_until").toInstant(),
                r.getString("room_id"),r.getLong("revision")),args);
    }
    private Ticket ticket(long user,long id,boolean lock) {
        return select("id=? AND user_id=?"+(lock?" FOR UPDATE":""),id,user).stream().findFirst().orElseThrow(Bank::missing);
    }
    public Map<String,Object> status(long user,long id) {
        Ticket t=ticket(user,id,false);
        var data=new LinkedHashMap<String,Object>();
        data.put("ticketId",""+id);
        data.put("queuedAt",t.queued()); data.put("expiresAt",t.expires());
        data.put("state",t.state()); data.put("elo",t.elo()); data.put("revision",t.revision());
        data.put("window",window(Duration.between(t.queued(),rooms.now()).toMillis()));
        if (t.room()!=null) data.put("attemptId",t.room());
        return data;
    }
    Object enqueue(long user,Rule rule) {
        rule.validate();
        var seat=rooms.active(user);
        if (seat!=null && seat.containsKey("ticketId")) {
            long id=Long.parseLong(seat.get("ticketId"));
            if (ticket(user,id,true).rule().pool().equals(rule.pool())) return status(user,id);
        }
        rooms.available(user);
        rooms.paper(rule,false);
        db.update("INSERT INTO duel_rating(user_id,exam) VALUES(?,?) ON DUPLICATE KEY UPDATE elo=elo",user,rule.exam());
        Integer elo=db.queryForObject("SELECT IF(pending_attempt_id IS NULL,elo,NULL) FROM duel_rating WHERE user_id=? AND exam=?",
                Integer.class,user,rule.exam());
        if (elo==null) throw new Failure(409,"RATING_PENDING","该考类上场排位待结算，可参加好友赛或选择其他考类");
        db.update("""
           INSERT INTO match_ticket(user_id,exam,point_id,item_count,elo,state,queued_at,expires_at)
           VALUES(?,?,?,?,?,'QUEUED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)+INTERVAL 120 SECOND)
           """,user,rule.exam(),rule.pointId(),rule.size(),elo);
        long id=rooms.newId();
        db.update("INSERT INTO duel_seat(user_id,ticket_id) VALUES(?,?)",user,id);
        return status(user,id);
    }
    Object cancel(long user,long id) {
        Ticket t=ticket(user,id,true);
        if ("MATCHED".equals(t.state())) throw new Failure(409,"MATCH_COMMITTED","已匹配成功，请恢复房间");
        if (Set.of("QUEUED","RESERVING").contains(t.state())) end(t,"CANCELLED");
        return status(user,id);
    }
    void clean(long user,long id) {
        try { queue.remove(ticket(user,id,false)); }
        catch (RuntimeException ignored) { /* 索引有期限，旧票无法通过数据库状态校验 */ }
    }
    private void end(Ticket t,String state) {
        db.update("UPDATE match_ticket SET state=?,revision=revision+1,lease_id=NULL,lease_until=NULL WHERE id=?",state,t.id());
        db.update("DELETE FROM duel_seat WHERE ticket_id=?",t.id());
    }
    private List<Ticket> lock(List<Long> ids) {
        return select("id IN (?,?) ORDER BY id FOR UPDATE",ids.get(0),ids.get(1));
    }
    private boolean claim(List<Long> ids,String pool,String lease) {
        var pair=lock(ids);
        Instant now=rooms.now();
        if (pair.size()!=2 || pair.stream().anyMatch(t->!"QUEUED".equals(t.state()) ||
                !t.rule().pool().equals(pool) || !now.isBefore(t.expires()))) return false;
        long diff=Math.abs((long)pair.get(0).elo()-pair.get(1).elo());
        if (pair.stream().anyMatch(t->diff>window(Duration.between(t.queued(),now).toMillis()))) return false;
        for(var t:pair) db.update("""
            UPDATE match_ticket SET state='RESERVING',lease_id=?,lease_until=UTC_TIMESTAMP(3)+INTERVAL 10 SECOND,
            revision=revision+1 WHERE id=?
            """,lease,t.id());
        return true;
    }
    private boolean build(List<Long> ids,String lease) {
        var pair=lock(ids);
        Instant now=rooms.now();
        if (pair.size()!=2 || pair.stream().anyMatch(t->!lease.equals(t.lease()) || !"RESERVING".equals(t.state())
                || !now.isBefore(t.expires()) || !now.isBefore(t.until()))) return false;
        Ticket a=pair.get(0),b=pair.get(1);
        long room=service.create(a.rule(),a.user(),b.user(),a.id()+"-"+b.id(),null);
        Instant commitTime=rooms.now();
        for(var t:pair) {
            if (!commitTime.isBefore(t.expires()) || !commitTime.isBefore(t.until())) throw new Failure(409,"LEASE_EXPIRED","预留到期");
            if (db.update("UPDATE duel_seat SET ticket_id=NULL,room_id=? WHERE ticket_id=? AND user_id=?",room,t.id(),t.user())!=1)
                throw new IllegalStateException("Seat changed");
            db.update("UPDATE match_ticket SET room_id=?,state='MATCHED',revision=revision+1,lease_id=NULL,lease_until=NULL WHERE id=?",room,t.id());
            events.publishEvent(new Matched(t.user(),t.id(),room,t.revision()+1,t.expires()));
        }
        return true;
    }
    private void recover(List<Long> ids,String lease,boolean failed) {
        tx.executeWithoutResult(status->{
            for(Ticket t:lock(ids)) if (lease.equals(t.lease())) {
                if (failed) end(t,"FAILED");
                else release(t);
            }
        });
    }
    private void release(Ticket t) {
        db.update("UPDATE match_ticket SET state='QUEUED',lease_id=NULL,lease_until=NULL,revision=revision+1 WHERE id=?",t.id());
    }
    public void sweep() {
        var stale=select("""
            state IN ('QUEUED','RESERVING') AND (expires_at<=UTC_TIMESTAMP(3) OR lease_until<=UTC_TIMESTAMP(3)) LIMIT 128
            """);
        for(Ticket row:stale) {
            tx.executeWithoutResult(s->{
                Ticket t=ticket(row.user(),row.id(),true);
                Instant now=rooms.now();
                if (!Set.of("QUEUED","RESERVING").contains(t.state())) return;
                if (!now.isBefore(t.expires())) end(t,"EXPIRED");
                else if (t.until()!=null && !now.isBefore(t.until())) release(t);
            });
        }
    }
    // 单 JVM 按 ID 游标分批修复 Redis 索引。Lua 后宕机的未认领票仍为 QUEUED。
    public void match() {
        var rows=select("state='QUEUED' AND id>? AND expires_at>UTC_TIMESTAMP(3) ORDER BY id LIMIT 256",cursor);
        cursor=rows.size()<256?0:rows.get(rows.size()-1).id();
        Map<String,Integer> pools=new LinkedHashMap<>();
        for(Ticket t:rows) { queue.put(t); pools.merge(t.rule().pool(),1,Integer::sum); }
        // 先修复队列，再并行领取互不重叠的票对。调度线程不持有数据库连接，等本轮全部结束才重建索引。
        pools.forEach((pool,size)->{
            if(size<8) {
                pair(pool,64);
                return;
            }
            var tasks=new CompletableFuture<?>[WORKERS];
            for(int i=0;i<WORKERS;i++)
                tasks[i]=CompletableFuture.runAsync(()->pair(pool,128/WORKERS),pairing);
            CompletableFuture.allOf(tasks).join();
        });
    }
    private void pair(String pool,int limit) {
        for(int i=0;i<limit;i++) {
            String lease=UUID.randomUUID().toString();
            var ids=queue.pair(pool,lease,rooms.now().toEpochMilli());
            if (ids.isEmpty()) break;
            if (!Boolean.TRUE.equals(tx.execute(s->claim(ids,pool,lease)))) continue;
            try { if (Boolean.TRUE.equals(tx.execute(s->build(ids,lease)))) continue; }
            catch (Failure f) { recover(ids,lease,"INSUFFICIENT_ITEMS".equals(f.code)); continue; }
            catch (RuntimeException failure) { recover(ids,lease,false); throw failure; }
            recover(ids,lease,false);
        }
    }
}
