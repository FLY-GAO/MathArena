package cn.matharena.assessment;

import cn.matharena.bank.*;
import cn.matharena.shared.Api.Failure;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.matharena.bank.Bank.*;

@Service
public class PracticeService {
    private final JdbcTemplate db;
    private final BankRepository bank;
    private final PaperCache cache;

    private final cn.matharena.messaging.PracticeEvents events;
    PracticeService(JdbcTemplate db,BankRepository bank,PaperCache cache,cn.matharena.messaging.PracticeEvents events) {
        this.events=events;
        this.db=db;
        this.bank=bank;
        this.cache=cache;
    }

    public record Practice(Filter filter,String source,int count,List<Long> questionIds,String recommendationId) {}
    public record Answer(String value) {}
    record Entry(long id,Instant start,Instant deadline,Instant closed,long revision) {}
    record Item(int slot,String versionId,String kind,String value,String verdict,String submissionId) {}
    record Feedback(String verdict,String expected,List<String> steps,String explanation) {}
    record Review(int slot,Paper question,String myValue,Feedback feedback,String submissionId) {}
    record Receipt(String submissionId,int slot,Instant acceptedAt,long revision,Feedback feedback) {}
    record Active(String state,String attemptId) {}

    private long newId() { return db.queryForObject("SELECT LAST_INSERT_ID()",Long.class); }

    // called inside Commands.run after locking the account
    Object create(long user, Practice req) {
        if (req.filter()==null || req.count()<1 || req.count()>50 ||
                !List.of("FREE","TOPIC","RANDOM","FAVORITE","REVIEW","RECOMMENDED").contains(Objects.toString(req.source(),"")))
            throw invalid("请选择练习范围和 1～50 题");
        if ("TOPIC".equals(req.source()) && req.filter().pointId()==null) throw invalid("请选择知识点");
        var ids = req.questionIds();
        if (ids!=null && (ids.size()!=req.count() || ids.contains(null) || new HashSet<>(ids).size()!=ids.size()))
            throw invalid("指定题号与题量不一致");
        expire(user);
        if (activeId(user)!=null) throw new Failure(409,"ACTIVE_SEAT","已有未完成的练习，请先继续或交卷");
        var refs=bank.select(user,req.filter(),"FAVORITE".equals(req.source()),ids,0,req.count(),ids==null,true);
        if (refs.size()!=req.count()) throw new Failure(422,"INSUFFICIENT_ITEMS","该范围内可用题目为 "+refs.size()+" 道，请调整题量");
        if ("REVIEW".equals(req.source())) {
            if(ids==null || ids.size()!=1 || db.queryForObject("SELECT COUNT(*) FROM review_item WHERE user_id=? AND question_id=?",
                    Integer.class,user,ids.get(0))!=1)throw missing();
        }
        String rec=req.recommendationId();
        if ("RECOMMENDED".equals(req.source())) {
            if (ids==null || ids.size()!=1 || rec==null || !rec.matches("[1-9][0-9]{0,17}") ||
                db.queryForObject("SELECT COUNT(*) FROM recommendation WHERE id=? AND user_id=? AND version_id=? AND exam=?",
                    Integer.class,rec,user,refs.get(0).versionId(),req.filter().exam())!=1)throw missing();
        } else if(rec!=null)throw invalid("推荐标识无效");
        db.update("INSERT INTO attempt(user_id,exam,deadline_at,recommendation_id) VALUES(?,?,UTC_TIMESTAMP(3)+INTERVAL 24 HOUR,?)",user,req.filter().exam(),rec);
        long id=newId();
        var args=new ArrayList<Object>();
        for(int i=0;i<refs.size();i++)Collections.addAll(args,id,i+1,refs.get(i).versionId());
        db.update("INSERT INTO attempt_item(attempt_id,slot,version_id) VALUES "+
                String.join(",",Collections.nCopies(refs.size(),"(?,?,?)")),args.toArray());
        return Map.of("state","RUNNING","attemptId",Long.toString(id));
    }

    private void expire(long user) {
        events.expire(user);
    }

    private Long activeId(long user) {
        return db.queryForList("SELECT id FROM attempt WHERE active_user=?",Long.class,user).stream().findFirst().orElse(null);
    }

    Active active(long user) {
        expire(user);
        Long id=activeId(user);
        return id==null ? new Active("IDLE",null) : new Active("RUNNING",id.toString());
    }

    private Entry entry(long user,long id,boolean lock) {
        return db.query("SELECT id,starts_at,deadline_at,closed_at,revision FROM attempt WHERE user_id=? AND id=?"+(lock?" FOR UPDATE":""),
            (r,i)->new Entry(id,r.getTimestamp(2).toInstant(),r.getTimestamp(3).toInstant(),
                r.getTimestamp(4)==null?null:r.getTimestamp(4).toInstant(),r.getLong(5)),user,id)
                .stream().findFirst().orElseThrow(Bank::missing);
    }

    private List<Item> items(long id) {
        return db.query("""
                SELECT i.slot,i.version_id,v.kind,s.input_value,s.verdict,s.id FROM attempt_item i
                JOIN question_version v ON i.version_id=v.id
                LEFT JOIN submission s ON i.attempt_id=s.attempt_id AND i.slot=s.slot
                WHERE i.attempt_id=? ORDER BY i.slot
                """,(r,n)->new Item(r.getInt(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6)),id);
    }

    private Instant now() { return db.queryForObject("SELECT UTC_TIMESTAMP(3)",java.sql.Timestamp.class).toInstant(); }

    Object answer(long user,long id,int slot,Answer answer) {
        Entry a=entry(user,id,true);
        Instant accepted=now();
        if (a.closed()!=null || !accepted.isBefore(a.deadline())) throw new Failure(410,"DEADLINE_REACHED","练习已结束");
        Item item=items(id).stream().filter(i->i.slot()==slot).findFirst().orElseThrow(Bank::missing);
        if (item.submissionId()!=null) throw new Failure(409,"SLOT_LOCKED","此题已提交");
        var solution=bank.solution(item.versionId());
        String verdict=Grading.grade(item.kind(),solution.expected(),answer.value());
        db.update("INSERT INTO submission(attempt_id,user_id,slot,input_value,verdict,accepted_at) VALUES(?,?,?,?,?,?)",
                id,user,slot,answer.value(),verdict,java.sql.Timestamp.from(accepted));
        long submitted=newId();
        db.update("""
                UPDATE attempt SET revision=revision+1,closed_at=IF(
                (SELECT COUNT(*) FROM submission WHERE attempt_id=?)=(SELECT COUNT(*) FROM attempt_item WHERE attempt_id=?),
                ?,NULL) WHERE id=?
                """,id,id,java.sql.Timestamp.from(accepted),id);
        events.closed(id);
        return new Receipt(Long.toString(submitted),slot,accepted,a.revision()+1,feedback(verdict,solution));
    }

    Object finish(long user,long id) {
        Entry a=entry(user,id,true);
        if (a.closed()==null) {
            db.update("UPDATE attempt SET revision=revision+1,closed_at=LEAST(deadline_at,UTC_TIMESTAMP(3)) WHERE id=?",id);
            events.closed(id);
            a=entry(user,id,false);
        }
        return Map.of("state","FINISHED","revision",a.revision(),"finishedAt",a.closed());
    }

    private Feedback feedback(String verdict,Solution solution) {
        return new Feedback(verdict,solution.expected(),solution.steps(),solution.explanation());
    }

    // 未答题即使提前交卷也只展示题面。先确认属主，再对已提交题号读取解析。
    private Review review(Item item) {
        Feedback result=item.submissionId()==null ? null : feedback(item.verdict(),bank.solution(item.versionId()));
        return new Review(item.slot(),cache.get(item.versionId()),item.value(),result,item.submissionId());
    }

    @Transactional
    public Object snapshot(long user,long id,boolean result) {
        expire(user);
        Entry a=entry(user,id,true);
        boolean done=a.closed()!=null;
        if (result && !done) throw new Failure(409,"RESULT_PENDING","尚未交卷");
        var rows=items(id);
        var reviews=rows.stream().map(this::review).toList();
        if (result) {
            var score=Map.of("nickname",db.queryForObject("SELECT nickname FROM account WHERE id=?",String.class,user),
                "correct",rows.stream().filter(i->"CORRECT".equals(i.verdict())).count(),
                "elapsedMs",Duration.between(a.start(),a.closed()).toMillis(),"result","PRACTICE");
            String state=db.queryForObject("SELECT state FROM outbox_event WHERE event_type='PRACTICE_FINISHED' AND attempt_id=?",String.class,id);
            return Map.of("attemptId",Long.toString(id),"state","FINISHED","me",score,"reviews",reviews,"projectionState",state);
        }
        var mine=Map.of("ready",true,"finished",done,"acceptedSlots",rows.stream().filter(i->i.submissionId()!=null).map(Item::slot).toList());
        return Map.of("attemptId",Long.toString(id),"mode","PRACTICE","state",done?"FINISHED":"RUNNING",
                "revision",a.revision(),"serverTime",now(),"itemCount",rows.size(),"startsAt",a.start(),
                "deadlineAt",a.deadline(),"items",reviews,"me",mine);
    }

    record HistoryRow(String attemptId,String mode,Instant closedAt,int correct,int answered,int total,String exam,int subjective) {}
    record History(List<HistoryRow> items,String nextCursor) {}

    History history(long user,long cursor,int limit) {
        expire(user);
        if (limit<1 || limit>100) throw invalid("记录条数超出范围");
        var rows=db.query("""
                SELECT a.id,a.closed_at,COALESCE(SUM(s.verdict='CORRECT'),0),COUNT(s.id),COUNT(*),a.exam,
                COALESCE(SUM(s.verdict='SELF_REVIEW'),0) FROM attempt a JOIN attempt_item i ON i.attempt_id=a.id
                LEFT JOIN submission s ON s.attempt_id=i.attempt_id AND s.slot=i.slot
                WHERE a.user_id=? AND a.closed_at IS NOT NULL AND a.id<? GROUP BY a.id ORDER BY a.id DESC LIMIT ?
                """,(r,n)->new HistoryRow(r.getString(1),"PRACTICE",r.getTimestamp(2).toInstant(),r.getInt(3),r.getInt(4),
                    r.getInt(5),r.getString(6),r.getInt(7)),user,cursor,limit+1);
        return new History(rows.stream().limit(limit).toList(),rows.size()>limit?rows.get(limit-1).attemptId():null);
    }
}
