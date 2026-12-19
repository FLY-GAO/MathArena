package cn.matharena.learning;

import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ReviewBook {
    private final JdbcTemplate db;
    public ReviewBook(JdbcTemplate db) { this.db=db; }

    // 同一题的结算可能乱序。锁账号后按实际时间合并人工操作和客观记录。
    public void rebuild(long user,long question) {
        var rows=db.query("""
            SELECT verdict,study_day,attempt_id,version_id,occurred_at,slot FROM learning_fact
            WHERE user_id=? AND question_id=? AND verdict<>'SELF_REVIEW'
            UNION ALL
            SELECT IF(mastered,'MARK','RESET'),DATE(acted_at+INTERVAL 8 HOUR),9223372036854775807,0,acted_at,id
            FROM mastery_action WHERE user_id=? AND question_id=?
            ORDER BY occurred_at,attempt_id,slot
            """,(r,i)->new Action(r.getString(1),r.getDate(2).toLocalDate(),r.getLong(3),r.getLong(4)),user,question,user,question);
        int errors=0,stage=0;
        LocalDate due=null;
        Action last=null;
        for(Action a:rows) {
            switch(a.kind()) {
                case "WRONG","MISSED" -> { errors++; last=a; stage=0; due=a.day().plusDays(1); }
                case "MARK" -> { stage=4; due=null; }
                case "RESET" -> { stage=0; due=a.day(); }
                case "CORRECT" -> {
                    if (due!=null && !a.day().isBefore(due)) {
                        stage++;
                        due=stage==4?null:a.day().plusDays(INTERVALS[stage]);
                    }
                }
            }
        }
        if (last!=null) db.update("""
            INSERT INTO review_item VALUES(?,?,?,?,?,?,?,?) AS incoming
            ON DUPLICATE KEY UPDATE version_id=incoming.version_id,last_attempt_id=incoming.last_attempt_id,
            last_verdict=incoming.last_verdict,wrong_count=incoming.wrong_count,stage=incoming.stage,due_day=incoming.due_day
            """,user,question,last.version(),last.attempt(),last.kind(),errors,stage,due);
    }
    private static final int[] INTERVALS={1,3,7,14};
    private record Action(String kind,LocalDate day,long attempt,long version) {}
}
