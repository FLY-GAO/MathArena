package cn.matharena.learning;

import cn.matharena.shared.*;
import cn.matharena.bank.Bank;
import cn.matharena.duel.Duel.Rule;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class Learning {
    private final JdbcTemplate db;
    private final Commands codec;
    private final Clock clock;
    private final ReviewBook book;
    public Learning(JdbcTemplate db,Commands codec,Clock clock,ReviewBook book) {
        this.db=db; this.codec=codec; this.clock=clock; this.book=book;
    }
    record PointStats(String pointId,String title,int attempts,int correct,Long averageMs,double mastery,boolean weak) {}
    record DayStats(LocalDate day,int answered,int correct,int missed,int selfReview) {}
    record Report(List<DayStats> days,List<PointStats> points,Instant projectedAt,int pending) {}

    Report report(long user,String exam,LocalDate from,LocalDate to) {
        new Rule(exam,2027,null,null).validate();
        if(to.isBefore(from)||to.isAfter(from.plusDays(365)))throw Bank.invalid("请选择不超过 366 天的范围");
        var days=db.query("""
            SELECT study_day,SUM(verdict IN ('CORRECT','WRONG')),SUM(verdict='CORRECT'),SUM(verdict='MISSED'),
            SUM(verdict='SELF_REVIEW') FROM learning_fact WHERE user_id=? AND exam=? AND study_day BETWEEN ? AND ?
            GROUP BY study_day ORDER BY study_day
            """,(r,i)->new DayStats(r.getDate(1).toLocalDate(),r.getInt(2),r.getInt(3),r.getInt(4),r.getInt(5)),user,exam,from,to);
        var points=db.query("""
            SELECT point_id,p.title,COUNT(*),SUM(verdict='CORRECT'),ROUND(AVG(elapsed_ms))
            FROM learning_fact f JOIN knowledge_point p ON f.point_id=p.id
            WHERE f.user_id=? AND f.exam=? AND study_day BETWEEN ? AND ? AND verdict IN ('CORRECT','WRONG')
            GROUP BY point_id,p.title ORDER BY point_id
            """,(r,i)->{
                int n=r.getInt(3),k=r.getInt(4);
                return new PointStats(r.getString(1),r.getString(2),n,k,r.getLong(5),(k+1.0)/(n+2),n>=5 && k*5<n*3);
            },user,exam,from,to);
        int pending=db.queryForObject("""
            SELECT COUNT(*) FROM outbox_event e WHERE e.state<>'DONE' AND
            ((e.event_type='PRACTICE_FINISHED' AND EXISTS(SELECT 1 FROM attempt a WHERE a.id=e.attempt_id AND a.user_id=? AND a.exam=?))
            OR (e.event_type='DUEL_FINISHED' AND EXISTS(SELECT 1 FROM duel_member m JOIN duel_room r ON m.room_id=r.id
                WHERE m.room_id=e.attempt_id AND m.user_id=? AND r.exam=?)))
            """,Integer.class,user,exam,user,exam);
        return new Report(days,points,clock.instant(),pending);
    }
    record Review(String questionId,String versionId,String lastAttemptId,String status,int wrongCount,LocalDate dueDay,
                  String lastVerdict,String stem,String title,String exam,int stage,boolean available) {}
    record Page(List<Review> items,String nextCursor) {}
    Page reviews(long user,String exam,String status,boolean due,Long pointId,long cursor,int limit) {
        if(limit<1||limit>100||!Set.of("ALL","LEARNING","MASTERED").contains(status))throw Bank.invalid("筛选条件无效");
        var rows=db.query("""
            SELECT b.question_id,b.version_id,b.last_attempt_id,b.wrong_count,b.due_day,b.last_verdict,v.stem,p.title,
            f.exam,b.stage,EXISTS(SELECT 1 FROM question q JOIN question_version x ON q.current_version_id=x.id
              JOIN version_exam e ON e.version_id=x.id JOIN knowledge_point k ON k.id=x.primary_point_id
              JOIN knowledge_point c ON k.parent_id=c.id WHERE q.id=b.question_id AND e.exam=f.exam
              AND x.syllabus_year=2027 AND x.status='PUBLISHED' AND x.kind<>'SUBJECTIVE' AND k.enabled AND c.enabled)
            FROM review_item b JOIN question_version v ON v.id=b.version_id JOIN knowledge_point p ON v.primary_point_id=p.id
            JOIN learning_fact f ON f.user_id=b.user_id AND f.attempt_id=b.last_attempt_id AND f.question_id=b.question_id
            WHERE b.user_id=? AND b.question_id>? AND (? IS NULL OR f.exam=?) AND (? IS NULL OR p.id=?)
            AND (?='ALL' OR IF(b.due_day IS NULL,'MASTERED','LEARNING')=?)
            AND (NOT ? OR b.due_day<=?) ORDER BY b.question_id LIMIT ?
            """,(r,i)->new Review(r.getString(1),r.getString(2),r.getString(3),r.getDate(5)==null?"MASTERED":"LEARNING",
                r.getInt(4),r.getObject(5,LocalDate.class),r.getString(6),r.getString(7),r.getString(8),r.getString(9),r.getInt(10),r.getBoolean(11)),
                user,cursor,exam,exam,pointId,pointId,status,status,due,LocalDate.now(clock),limit+1);
        return new Page(rows.stream().limit(limit).toList(),rows.size()>limit?rows.get(limit-1).questionId():null);
    }
    Review mark(long user,long id,boolean mastered) {
        if(id<1||db.queryForObject("SELECT COUNT(*) FROM review_item WHERE user_id=? AND question_id=?",Integer.class,user,id)==0)
            throw Bank.missing();
        db.update("INSERT INTO mastery_action(user_id,question_id,mastered) VALUES(?,?,?)",user,id,mastered);
        book.rebuild(user,id);
        return reviews(user,null,"ALL",false,null,id-1,1).items().get(0);
    }

    record Evidence(int attempts,int correct,LocalDate dueDay) {}
    record Suggestion(String id,Bank.Preview question,String reason,String ruleRevision,Evidence evidence) {}
    record Candidate(Bank.Preview preview,int n,int k,LocalDate due,int priority) {}
    List<Suggestion> suggest(long user,Rule rule) {
        rule.validate();
        // 一次查询选候选并取得公开题面，不在写事务中访问 Redis。
        var candidates=db.query("""
            WITH stats AS (
              SELECT point_id,COUNT(*) n,SUM(verdict='CORRECT') k FROM learning_fact
              WHERE user_id=? AND exam=? AND verdict IN ('CORRECT','WRONG') GROUP BY point_id
            )
            SELECT q.id,v.id,v.kind,v.difficulty,v.stem,v.options_json,p.id,f.user_id IS NOT NULL,
            COALESCE(s.n,0),COALESCE(s.k,0),b.due_day,
            CASE WHEN b.due_day<=? THEN 1 WHEN s.n>=5 AND s.k*5<s.n*3 THEN 2
                 WHEN s.n IS NULL THEN 3 ELSE 4 END priority
            FROM question q JOIN question_version v ON q.current_version_id=v.id
            JOIN version_exam e ON e.version_id=v.id JOIN knowledge_point p ON p.id=v.primary_point_id
            JOIN knowledge_point c ON c.id=p.parent_id LEFT JOIN stats s ON s.point_id=p.id
            LEFT JOIN review_item b ON b.user_id=? AND b.question_id=q.id
            LEFT JOIN favorite f ON f.user_id=? AND f.question_id=q.id
            WHERE e.exam=? AND v.syllabus_year=2027 AND v.status='PUBLISHED' AND v.kind<>'SUBJECTIVE' AND p.enabled AND c.enabled
            AND (? IS NULL OR p.id=?) AND (b.user_id IS NULL OR b.due_day<=?)
            AND (v.difficulty<=2 OR EXISTS(SELECT 1 FROM stats) OR b.due_day IS NOT NULL)
            AND NOT EXISTS(SELECT 1 FROM learning_fact l WHERE l.user_id=? AND l.version_id=v.id
                AND l.occurred_at>UTC_TIMESTAMP(3)-INTERVAL 30 MINUTE)
            ORDER BY priority,b.due_day,(COALESCE(s.k,0)+1)/(COALESCE(s.n,0)+2),v.difficulty,q.id LIMIT ?
            """,(r,i)->new Candidate(new Bank.Preview(r.getString(1),new Bank.Paper(r.getString(2),r.getString(3),r.getInt(4),
                    r.getString(5),List.of(codec.read(r.getString(6),Bank.Option[].class)),List.of(r.getString(7))),r.getBoolean(8)),
                    r.getInt(9),r.getInt(10),r.getObject(11,LocalDate.class),r.getInt(12)),
            user,rule.exam(),LocalDate.now(clock),user,user,rule.exam(),rule.pointId(),rule.pointId(),LocalDate.now(clock),user,rule.size());
        var result=new ArrayList<Suggestion>();
        for(Candidate c:candidates) {
            String reason=switch(c.priority()) {
                case 1 -> "到期错题";
                case 2 -> "薄弱知识点";
                case 3 -> "未练知识点";
                default -> "巩固练习";
            };
            db.update("""
                INSERT INTO recommendation(user_id,version_id,exam,rule_revision,reason,attempts,correct,due_day)
                VALUES(?,?,?,'r1',?,?,?,?)
                """,user,c.preview().current().versionId(),rule.exam(),reason,c.n(),c.k(),c.due());
            String id=db.queryForObject("SELECT LAST_INSERT_ID()",String.class);
            result.add(new Suggestion(id,c.preview(),reason,"r1",new Evidence(c.n(),c.k(),c.due())));
        }
        return result;
    }
}
