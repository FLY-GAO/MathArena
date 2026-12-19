package cn.matharena.settlement;

import cn.matharena.learning.ReviewBook;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class Settlement {
    private final JdbcTemplate db;
    private final ReviewBook reviews;
    public Settlement(JdbcTemplate db,ReviewBook reviews) { this.db=db; this.reviews=reviews; }

    private record Member(long user,String result,int elo) {}
    // 由消费者在去重事务内调用。消息仅提供事件 ID，计分所需事实全部回表。
    public void apply(String type,long id) {
        if ("PRACTICE_FINISHED".equals(type)) {
            long user=db.queryForObject("SELECT user_id FROM attempt WHERE id=? AND closed_at IS NOT NULL",Long.class,id);
            project(id,user,false);
        } else if ("DUEL_FINISHED".equals(type)) {
            var players=db.query("""
                SELECT m.user_id,m.outcome,COALESCE(d.elo,1200) FROM duel_room r
                JOIN duel_member m ON r.id=m.room_id
                LEFT JOIN duel_rating d ON d.exam=r.exam AND d.user_id=m.user_id
                WHERE r.id=? AND r.state='FINISHED' ORDER BY m.user_id
                """,(r,i)->new Member(r.getLong(1),r.getString(2),r.getInt(3)),id);
            if(players.size()!=2)throw new IllegalStateException("Not a closed room");
            for(var p:players)project(id,p.user(),true);
            if(Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM duel_room WHERE id=? AND mode='RANKED'
                AND EXISTS(SELECT 1 FROM duel_answer WHERE room_id=?))
                """,Boolean.class,id,id))) {
                // 同考类上一局的 pending 指针是更新前提。第二行失败时第一行也必须回滚。
                Member a=players.get(0), b=players.get(1);
                int delta=Elo.delta(a.elo(),b.elo(),a.result());
                change(id,a,delta);
                change(id,b,-delta);
                db.update("UPDATE board_revision SET revision=revision+1 WHERE id=1");
            }
        } else throw new IllegalArgumentException("Unknown event");
    }

    private void change(long room,Member m,int delta) {
        db.update("""
            INSERT INTO rating_ledger SELECT id,?,exam,?,?,DATE(closed_at+INTERVAL 8 HOUR)
            FROM duel_room WHERE id=?
            """,m.user(),m.elo(),delta,room);
        if (db.update("""
            UPDATE duel_rating SET elo=elo+?,pending_attempt_id=NULL
            WHERE user_id=? AND pending_attempt_id=? AND elo=?
            """,delta,m.user(),room,m.elo())!=1)throw new IllegalStateException("Rating mismatch");
    }

    private static final String PRACTICE="""
        SELECT a.id,s.user_id,s.slot,a.exam,i.version_id,s.verdict,s.accepted_at,a.starts_at,s.id
        FROM attempt a JOIN submission s ON a.id=s.attempt_id
        JOIN attempt_item i ON i.attempt_id=s.attempt_id AND i.slot=s.slot
        WHERE a.id=? AND s.user_id=?
        """;
    private static final String DUEL="""
        SELECT r.id,m.user_id,i.slot,r.exam,i.version_id,
        IF(s.id IS NULL,'MISSED',IF(s.correct,'CORRECT','WRONG')),COALESCE(s.accepted_at,r.closed_at),r.starts_at,s.id
        FROM duel_room r JOIN duel_member m ON r.id=m.room_id JOIN duel_item i ON r.id=i.room_id
        LEFT JOIN duel_answer s ON s.room_id=r.id AND s.user_id=m.user_id AND s.slot=i.slot
        WHERE r.id=? AND m.user_id=?
        """;

    private void project(long id,long user,boolean duel) {
        db.queryForObject("SELECT id FROM account WHERE id=? FOR UPDATE",Long.class,user);
        db.update("""
            INSERT INTO learning_fact
            WITH raw_rows(aid,uid,slot,exam,vid,verdict,ts,started,seq) AS (
            """+(duel?DUEL:PRACTICE)+"""
            )
            SELECT aid,uid,slot,exam,vid,v.question_id,v.primary_point_id,verdict,ts,DATE(ts+INTERVAL 8 HOUR),
            IF(seq IS NULL,NULL,TIMESTAMPDIFF(MICROSECOND,
                COALESCE(LAG(ts) OVER(ORDER BY seq IS NULL,seq),started),ts) DIV 1000)
            FROM raw_rows JOIN question_version v ON v.id=vid
            """,id,user);
        for(long question:db.queryForList("SELECT question_id FROM learning_fact WHERE attempt_id=? AND user_id=? AND verdict<>'SELF_REVIEW'",
                Long.class,id,user))reviews.rebuild(user,question);
    }
}
