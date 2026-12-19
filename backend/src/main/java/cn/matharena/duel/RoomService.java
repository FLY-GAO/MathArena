package cn.matharena.duel;

import cn.matharena.bank.*;
import cn.matharena.shared.Api.Failure;
import java.time.*;
import java.util.*;
import java.sql.Timestamp;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.matharena.duel.Duel.*;

@Service
public class RoomService {
    private final RoomRepository rooms;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;
    private final int seconds;

    public RoomService(RoomRepository rooms,JdbcTemplate db,TransactionTemplate tx,
                       ApplicationEventPublisher events,@Value("${MA_DUEL_SECONDS:600}") int seconds) {
        this.rooms=rooms; this.db=db; this.tx=tx; this.events=events;
        if (seconds<1 || seconds>7200) throw new IllegalArgumentException("MA_DUEL_SECONDS");
        this.seconds=seconds;
    }
    private void signal(long id,String type) { events.publishEvent(new Changed(id,type)); }
    private void member(long id,long user) {
        db.update("INSERT INTO duel_member(room_id,user_id) VALUES(?,?)",id,user);
    }
    // 调用方已在事务内锁定票或账号。邀请码在库内仅保留摘要。
    public long create(Rule rule,long host,Long guest,String pair,String code) {
        boolean ranked=guest!=null;
        db.update("""
            INSERT INTO duel_room(mode,state,exam,point_id,item_count,duration_sec,due_at,pair_key,invite_hash)
            VALUES(?,?,?,?,?,?,TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(3)),?,UNHEX(SHA2(?,256)))
            """,ranked?"RANKED":"FRIEND",ranked?"READY":"INVITING",rule.exam(),rule.pointId(),rule.size(),seconds,
            ranked?30:300,pair,code);
        long id=rooms.newId();
        member(id,host);
        if (ranked) {
            member(id,guest);
            rooms.freeze(id,rule);
        } else db.update("INSERT INTO duel_seat(user_id,room_id) VALUES(?,?)",host,id);
        return id;
    }
    public Object join(long user,String code) {
        rooms.available(user);
        long id=db.queryForList("SELECT id FROM duel_room WHERE invite_hash=UNHEX(SHA2(?,256))",Long.class,code)
                .stream().findFirst().orElseThrow(Bank::missing);
        Room r=rooms.find(id,true);
        if (!"INVITING".equals(r.state()) || !rooms.now().isBefore(r.due())) throw closed();
        rooms.freeze(id,r.rule());
        member(id,user);
        db.update("INSERT INTO duel_seat(user_id,room_id) VALUES(?,?)",user,id);
        db.update("""
            UPDATE duel_room SET state='READY',revision=revision+1,invite_hash=NULL,
            due_at=UTC_TIMESTAMP(3)+INTERVAL 30 SECOND WHERE id=?
            """,id);
        signal(id,"PROGRESS");
        return Map.of("attemptId",Long.toString(id),"state","READY");
    }
    public Object withdraw(long user,long id) {
        Room r=rooms.find(id,true);
        rooms.require(id,user);
        if (!"INVITING".equals(r.state())) throw closed();
        cancel(id);
        return Map.of("accepted",true);
    }
    private void cancel(long id) {
        db.update("UPDATE duel_room SET state='CANCELLED',revision=revision+1,closed_at=UTC_TIMESTAMP(3),invite_hash=NULL WHERE id=?",id);
        db.update("DELETE FROM duel_seat WHERE room_id=?",id);
        signal(id,"CANCELLED");
    }
    private Failure closed() { return new Failure(410,"DEADLINE_REACHED","当前阶段已结束，请刷新对局"); }
    public void ready(long user,long id) {
        tx.executeWithoutResult(status->{
            Room r=rooms.find(id,true);
            var player=rooms.require(id,user);
            if (!"READY".equals(r.state()) || !rooms.now().isBefore(r.due())) throw closed();
            if (player.ready()) return;
            db.update("UPDATE duel_member SET ready=1 WHERE room_id=? AND user_id=?",id,user);
            boolean start=rooms.members(id).stream().allMatch(Player::ready);
            if (start) db.update("""
                UPDATE duel_room SET state='RUNNING',revision=revision+1,starts_at=UTC_TIMESTAMP(3),
                due_at=TIMESTAMPADD(SECOND,duration_sec,UTC_TIMESTAMP(3)) WHERE id=?
                """,id);
            else bump(id);
            signal(id,start?"STARTED":"PROGRESS");
        });
    }
    private void bump(long id) { db.update("UPDATE duel_room SET revision=revision+1 WHERE id=?",id); }

    private record AnswerInput(Instant at,boolean finished,int answered,boolean taken,String kind,String expected) {}

    // Commands 先锁账号并重放已提交回执。只有拿到房间锁后的数据库时钟可以决定新答案的有效性。
    public Object answer(long user,long id,int slot,String value) {
        Room room=rooms.find(id,true);
        // 时钟和资格、指定题号、判分字段一次读出。以本人席位为主表，保留越权与无效题号的错误顺序。
        var input=db.query("""
            SELECT UTC_TIMESTAMP(3),m.finished_at,
              (SELECT COUNT(*) FROM duel_answer a WHERE a.room_id=m.room_id AND a.user_id=m.user_id),
              EXISTS(SELECT 1 FROM duel_answer a WHERE a.room_id=m.room_id AND a.user_id=m.user_id AND a.slot=?),
              v.kind,s.expected
            FROM duel_member m
            LEFT JOIN duel_item i ON i.room_id=m.room_id AND i.slot=?
            LEFT JOIN question_version v ON v.id=i.version_id
            LEFT JOIN solution s ON s.version_id=i.version_id
            WHERE m.room_id=? AND m.user_id=?
            """,(r,i)->new AnswerInput(r.getTimestamp(1).toInstant(),r.getTimestamp(2)!=null,
                r.getInt(3),r.getBoolean(4),r.getString(5),r.getString(6)),slot,slot,id,user)
                .stream().findFirst().orElseThrow(Bank::missing);
        Instant at=input.at();
        if (!"RUNNING".equals(room.state()) || !accepts(room.start(),room.due(),at)) throw closed();
        if (input.finished() || input.taken()) throw new Failure(409,"SLOT_LOCKED","已提交，不能重复作答");
        if (value==null || value.length()>80) throw Bank.invalid("答案长度无效");
        if (input.kind()==null || input.expected()==null) throw Bank.missing();
        String verdict=Grading.grade(input.kind(),input.expected(),value);
        db.update("INSERT INTO duel_answer(room_id,user_id,slot,input_value,correct,accepted_at) VALUES(?,?,?,?,?,?)",
                id,user,slot,value,"CORRECT".equals(verdict),Timestamp.from(at));
        long submission=rooms.newId();
        // 未答满且本人尚未交卷时不可能关场，无需重新聚合双方成绩。
        if (input.answered()+1==room.rule().size()) {
            finishMember(id,user,at);
            advance(room,at);
        } else progress(id);
        return Map.of("submissionId",Long.toString(submission),"slot",slot,"acceptedAt",at,"revision",room.revision()+1);
    }
    private void finishMember(long id,long user,Instant at) {
        db.update("UPDATE duel_member SET finished_at=? WHERE room_id=? AND user_id=?",Timestamp.from(at),id,user);
    }
    private void progress(long id) {
        bump(id);
        signal(id,"PROGRESS");
    }
    private Instant finishedAt(long id,long user) {
        return db.query("SELECT finished_at FROM duel_member WHERE room_id=? AND user_id=?",
            (rs,i)->Optional.ofNullable(rs.getTimestamp(1)).map(Timestamp::toInstant),id,user)
            .stream().findFirst().orElseThrow(Bank::missing).orElse(null);
    }
    public Object finish(long user,long id) {
        Room room=rooms.find(id,true);
        Instant at=rooms.now();
        Instant finished=finishedAt(id,user);
        if (finished==null) {
            if (!"RUNNING".equals(room.state())) throw closed();
            if (!at.isBefore(room.due())) {
                timeout(room);
                finished=room.due();
            }
            else {
                finishMember(id,user,at);
                advance(room,at);
                finished=at;
            }
            room=rooms.find(id,false);
        }
        return Map.of("state",room.state(),"revision",room.revision(),"finishedAt",finished);
    }
    private void advance(Room r,Instant at) {
        var players=rooms.members(r.id());
        if (players.stream().anyMatch(p->p.finish()==null)) {
            progress(r.id());
            return;
        }
        boolean rated="RANKED".equals(r.mode()) && players.stream().anyMatch(p->p.answered()>0);
        for(int i=0;i<2;i++) {
            var me=players.get(i);
            var other=players.get(1-i);
            long ms=elapsed(r.start(),r.due(),me.last(),me.answered(),r.rule().size());
            long theirs=elapsed(r.start(),r.due(),other.last(),other.answered(),r.rule().size());
            db.update("UPDATE duel_member SET correct_count=?,elapsed_ms=?,outcome=? WHERE room_id=? AND user_id=?",
                    me.correct(),ms,outcome(me.correct(),ms,other.correct(),theirs),r.id(),me.user());
            if (rated) db.update("UPDATE duel_rating SET pending_attempt_id=? WHERE user_id=? AND exam=?",r.id(),me.user(),r.rule().exam());
        }
        db.update("UPDATE duel_room SET state='FINISHED',revision=revision+1,closed_at=? WHERE id=?",Timestamp.from(at),r.id());
        db.update("DELETE FROM duel_seat WHERE room_id=?",r.id());
        db.update("INSERT INTO outbox_event(event_id,event_type,attempt_id) VALUES(?,'DUEL_FINISHED',?)",UUID.randomUUID().toString(),r.id());
        signal(r.id(),"FINISHED");
    }
    private void timeout(Room r) {
        if (!"RUNNING".equals(r.state())) { cancel(r.id()); return; }
        db.update("UPDATE duel_member SET finished_at=? WHERE room_id=? AND finished_at IS NULL",Timestamp.from(r.due()),r.id());
        advance(r,r.due());
    }
    public void expire(long id) {
        tx.executeWithoutResult(status->{
            Room r=rooms.find(id,true);
            if (!Set.of("FINISHED","CANCELLED").contains(r.state()) && !rooms.now().isBefore(r.due())) timeout(r);
        });
    }
    public void sweep() {
        db.queryForList("""
            SELECT id FROM duel_room WHERE state IN ('INVITING','READY','RUNNING')
            AND due_at<=UTC_TIMESTAMP(3) ORDER BY due_at LIMIT 64
            """,Long.class).forEach(this::expire);
    }
}
