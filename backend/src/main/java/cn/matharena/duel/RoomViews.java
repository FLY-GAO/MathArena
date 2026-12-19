package cn.matharena.duel;

import java.util.*;
import cn.matharena.bank.*;
import cn.matharena.shared.Api.Failure;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import static cn.matharena.duel.Duel.*;

@Service
public class RoomViews {
    private final RoomRepository rooms;
    private final JdbcTemplate db;
    private final PaperCache cache;
    private final BankRepository bank;
    public RoomViews(RoomRepository rooms,JdbcTemplate db,PaperCache cache,BankRepository bank) {
        this.rooms=rooms; this.db=db; this.cache=cache; this.bank=bank;
    }
    // 推送和 HTTP 快照共用同一份字段白名单。
    public Map<String,Object> progress(long user,long id) {
        var data=progressForUsers(id,Set.of(user)).get(user);
        if(data==null)throw Bank.missing();
        return data;
    }

    // 只遍历本房成员，不遍历在线连接。每个成员分别生成自己的题号和对手摘要。
    public Map<Long,Map<String,Object>> progressForUsers(long id,Set<Long> recipients) {
        if(recipients.isEmpty())return Map.of();
        var snapshot=rooms.progress(id);
        var room=snapshot.room();
        var players=snapshot.members();
        var view=new LinkedHashMap<String,Object>();
        view.put("attemptId",Long.toString(id));
        view.put("mode",room.mode());
        view.put("state",room.state());
        view.put("revision",room.revision());
        view.put("itemCount",room.rule().size());
        view.put("serverTime",snapshot.time());
        view.put("exam",room.rule().exam());
        if (room.start()!=null) view.put("startsAt",room.start());
        view.put("deadlineAt",room.due());
        Map<Long,Map<String,Object>> result=new LinkedHashMap<>();
        for(var me:players) {
            if(!recipients.contains(me.user()))continue;
            var personal=new LinkedHashMap<>(view);
            personal.put("me",Map.of("ready",me.ready(),"acceptedSlots",me.slots(),"finished",me.finished()));
            for(var other:players) if(other.user()!=me.user())
                personal.put("opponent",Map.of("nickname",other.name(),"answered",other.slots().size(),
                        "ready",other.ready(),"finished",other.finished()));
            result.put(me.user(),personal);
        }
        return result;
    }
    public Object snapshot(long user,long id) {
        var data=progress(user,id);
        if (data.containsKey("startsAt")) {
            var versions=db.queryForList("SELECT version_id FROM duel_item WHERE room_id=? ORDER BY slot",String.class,id);
            var items=new ArrayList<>();
            for(String v:versions) items.add(Map.of("slot",items.size()+1,"question",cache.get(v)));
            data.put("items",items);
        }
        return data;
    }
    record Row(int slot,String version,String submission,String value,boolean correct) {}
    public Object result(long user,long id) {
        rooms.require(id,user);
        if (!"FINISHED".equals(rooms.find(id,false).state())) throw new Failure(409,"RESULT_PENDING","双方交卷后可查看结果");
        rooms.checkFree(user);
        var result=new LinkedHashMap<String,Object>();
        result.put("attemptId",Long.toString(id));
        result.put("state","FINISHED");
        result.put("projectionState",db.queryForObject("SELECT state FROM outbox_event WHERE event_type='DUEL_FINISHED' AND attempt_id=?",String.class,id));
        db.query("""
            SELECT m.user_id,a.nickname,m.correct_count,m.elapsed_ms,m.outcome,l.delta FROM duel_member m
            JOIN account a ON a.id=m.user_id LEFT JOIN rating_ledger l ON l.room_id=m.room_id AND l.user_id=m.user_id WHERE m.room_id=?
            """,r->{
            var score=new LinkedHashMap<String,Object>();
            score.put("nickname",r.getString(2));score.put("correct",r.getInt(3));
            score.put("elapsedMs",r.getLong(4));score.put("result",r.getString(5));
            if(r.getObject(6)!=null)score.put("delta",r.getInt(6));
            result.put(r.getLong(1)==user?"me":"opponent",score);
        },id);
        var rows=db.query("""
            SELECT i.slot,i.version_id,s.id,s.input_value,s.correct FROM duel_item i
            LEFT JOIN duel_answer s ON s.room_id=i.room_id AND s.slot=i.slot AND s.user_id=?
            WHERE i.room_id=? ORDER BY i.slot
            """,(r,i)->new Row(r.getInt(1),r.getString(2),r.getString(3),r.getString(4),r.getBoolean(5)),user,id);
        var reviews=new ArrayList<>();
        for(var row:rows) {
            var review=new LinkedHashMap<String,Object>();
            review.put("slot",row.slot());
            review.put("question",cache.get(row.version()));
            if (row.submission()!=null) {
                var s=bank.solution(row.version());
                review.put("submissionId",row.submission());
                review.put("myValue",row.value());
                review.put("feedback",Map.of("verdict",row.correct()?"CORRECT":"WRONG","steps",s.steps(),
                        "expected",s.expected(),"explanation",s.explanation()));
            }
            reviews.add(review);
        }
        result.put("reviews",reviews);
        return result;
    }
    public Object recent(long user) {
        return db.query("""
            SELECT r.id,r.mode,r.exam,m.outcome,r.closed_at FROM duel_member m JOIN duel_room r ON r.id=m.room_id
            WHERE m.user_id=? AND r.state='FINISHED' ORDER BY r.id DESC LIMIT 20
            """,(r,i)->Map.of("attemptId",r.getString(1),"mode",r.getString(2),"exam",r.getString(3),
                "result",r.getString(4),"closedAt",r.getTimestamp(5).toInstant()),user);
    }
}
