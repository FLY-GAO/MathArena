package cn.matharena.duel;

import cn.matharena.bank.Bank;
import cn.matharena.shared.Api.Failure;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import static cn.matharena.duel.Duel.*;

@Repository
public class RoomRepository {
    final JdbcTemplate db;
    private final cn.matharena.messaging.PracticeEvents events;
    RoomRepository(JdbcTemplate db,cn.matharena.messaging.PracticeEvents events) { this.db=db; this.events=events; }
    public Instant now() { return db.queryForObject("SELECT UTC_TIMESTAMP(3)",Timestamp.class).toInstant(); }
    public long newId() { return db.queryForObject("SELECT LAST_INSERT_ID()",Long.class); }
    public void available(long user) {
        events.expire(user);
        if (db.queryForObject("SELECT EXISTS(SELECT 1 FROM attempt WHERE active_user=?) OR EXISTS(SELECT 1 FROM duel_seat WHERE user_id=?)",
                Boolean.class,user,user)) throw new Failure(409,"ACTIVE_SEAT","请先结束当前练习、匹配或对局");
    }
    public List<Long> paper(Rule rule,boolean lock) {
        rule.validate();
        String sql="""
            SELECT v.id FROM question q JOIN question_version v ON q.current_version_id=v.id
            JOIN version_exam e ON e.version_id=v.id JOIN knowledge_point p ON p.id=v.primary_point_id
            JOIN knowledge_point c ON p.parent_id=c.id
            WHERE e.exam=? AND v.syllabus_year=? AND v.kind IN ('SINGLE','NUMERIC')
            AND v.status='PUBLISHED' AND p.enabled AND c.enabled AND (? IS NULL OR p.id=?)
            """;
        var ids=db.queryForList(sql+(lock?" FOR SHARE":""),Long.class,rule.exam(),rule.syllabusYear(),rule.pointId(),rule.pointId());
        if (ids.size()<rule.size()) throw new Failure(422,"INSUFFICIENT_ITEMS","该范围可用客观题 "+ids.size()+" 道，请减少题量");
        Collections.shuffle(ids);
        return ids.subList(0,rule.size());
    }
    void freeze(long room,Rule rule) {
        var versions=paper(rule,true);
        var args=new ArrayList<Object>();
        for(int i=0;i<versions.size();i++)Collections.addAll(args,room,i+1,versions.get(i));
        db.update("INSERT INTO duel_item(room_id,slot,version_id) VALUES "+
                String.join(",",Collections.nCopies(versions.size(),"(?,?,?)")),args.toArray());
    }
    private static Room room(long id,java.sql.ResultSet r) throws java.sql.SQLException {
        Timestamp start=r.getTimestamp("starts_at");
        return new Room(id,r.getString("mode"),r.getString("state"),
            new Rule(r.getString("exam"),2027,r.getString("point_id"),r.getInt("item_count")),
            r.getInt("duration_sec"),r.getLong("revision"),start==null?null:start.toInstant(),r.getTimestamp("due_at").toInstant());
    }
    public Room find(long id,boolean lock) {
        return db.query("SELECT * FROM duel_room WHERE id=?"+(lock?" FOR UPDATE":""),(r,i)->room(id,r),id)
                .stream().findFirst().orElseThrow(Bank::missing);
    }

    record MemberProgress(long user,String name,boolean ready,boolean finished,List<Integer> slots) {}
    record Progress(Room room,Instant time,List<MemberProgress> members) {}

    // 一条非锁定一致性读得到修订号、成员和已答题号。单房至多 2 人 × 5 题，不读答案或正误。
    Progress progress(long id) {
        return db.query("""
            SELECT r.mode,r.state,r.exam,r.point_id,r.item_count,r.duration_sec,r.revision,r.starts_at,r.due_at,
                   UTC_TIMESTAMP(3) AS observed,m.user_id,a.nickname,m.ready,m.finished_at,s.slot
            FROM duel_room r JOIN duel_member m ON m.room_id=r.id JOIN account a ON a.id=m.user_id
            LEFT JOIN duel_answer s ON s.room_id=m.room_id AND s.user_id=m.user_id
            WHERE r.id=? ORDER BY m.user_id,s.slot
            """,rs->{
                if(!rs.next())throw Bank.missing();
                Room room=room(id,rs);
                var observed=rs.getTimestamp("observed").toInstant();
                var members=new ArrayList<MemberProgress>(2);
                MemberProgress member=null;
                do {
                    long user=rs.getLong("user_id");
                    if(member==null || member.user()!=user) {
                        member=new MemberProgress(user,rs.getString("nickname"),rs.getBoolean("ready"),
                                rs.getTimestamp("finished_at")!=null,new ArrayList<>());
                        members.add(member);
                    }
                    int slot=rs.getInt("slot");
                    if(!rs.wasNull())member.slots().add(slot);
                } while(rs.next());
                return new Progress(room,observed,members);
            },id);
    }
    List<Player> members(long room) {
        return db.query("""
            SELECT m.user_id,a.nickname,m.ready,m.finished_at,COUNT(s.slot),COALESCE(SUM(s.correct),0),MAX(s.accepted_at)
            FROM duel_member m JOIN account a ON a.id=m.user_id
            LEFT JOIN duel_answer s ON s.room_id=m.room_id AND s.user_id=m.user_id
            WHERE m.room_id=? GROUP BY m.user_id,a.nickname,m.ready,m.finished_at ORDER BY m.user_id
            """,(r,i)->new Player(r.getLong(1),r.getString(2),r.getBoolean(3),
            r.getTimestamp(4)==null?null:r.getTimestamp(4).toInstant(),r.getInt(5),r.getInt(6),
            r.getTimestamp(7)==null?null:r.getTimestamp(7).toInstant()),room);
    }
    Player require(long room,long user) {
        return members(room).stream().filter(m->m.user()==user).findFirst().orElseThrow(Bank::missing);
    }
    public Map<String,String> active(long user) {
        return db.query("""
            SELECT s.room_id,s.ticket_id,COALESCE(r.state,t.state) FROM duel_seat s
            LEFT JOIN duel_room r ON r.id=s.room_id LEFT JOIN match_ticket t ON t.id=s.ticket_id WHERE s.user_id=?
            """,(r,i)->r.getString(1)==null?Map.of("state",r.getString(3),"ticketId",r.getString(2)):
                Map.of("state",r.getString(3),"attemptId",r.getString(1),"mode","DUEL"),user).stream().findFirst().orElse(null);
    }
    public void checkFree(long user) {
        if (active(user)!=null) throw new Failure(409,"ACTIVE_SEAT","竞技期间不可开启练习或查看历史解析");
    }
}
