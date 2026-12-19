package cn.matharena.bank;

import cn.matharena.shared.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import static cn.matharena.bank.Bank.*;

@Service
class EditorialService {
    private final JdbcTemplate db;
    private final Commands codec;
    private final BankRepository bank;

    EditorialService(JdbcTemplate db, Commands codec, BankRepository bank) {
        this.db=db;
        this.codec=codec;
        this.bank=bank;
    }

    record PointEdit(String title,String code,String subject,Long parentId,boolean enabled) {}
    record Decision(long revision,String reason) {}
    record Import(String schemaVersion,List<Draft> rows) {}
    record RowError(int row,String field,String reason) {}
    record Batch(String id,String state,int rowCount,List<RowError> errors) {}
    record Page(List<Version> items,String nextCursor) {}

    private long id() { return db.queryForObject("SELECT LAST_INSERT_ID()",Long.class); }
    private void audit(long actor,String action,long target,String reason) {
        db.update("INSERT INTO bank_audit(actor_id,action,target_id,reason) VALUES(?,?,?,?)",actor,action,target,reason);
    }
    private void text(String value,int max,String name) {
        if (value==null || value.isBlank() || value.length()>max) throw invalid(name+"为空或超长");
    }

    Object edit(long actor,Long point,PointEdit e) {
        text(e.title(),80,"标题");
        if (point==null) {
            if (e.code()==null || !e.code().matches("[A-Za-z0-9_]{1,48}") ||
                    !List.of("CALCULUS","LINEAR_ALGEBRA","PROBABILITY_STATS").contains(Objects.toString(e.subject(),"")))
                throw invalid("编号或学科无效");
            if (e.parentId()!=null && db.queryForObject("""
                    SELECT COUNT(*) FROM knowledge_point WHERE id=? AND parent_id IS NULL AND subject=? AND enabled
                    """,Integer.class,e.parentId(),e.subject())!=1) throw invalid("请选择同学科已启用的章节");
            db.update("INSERT INTO knowledge_point(title,code,subject,parent_id,enabled) VALUES(?,?,?,?,?)",
                    e.title(),e.code(),e.subject(),e.parentId(),e.enabled());
            point=id();
        } else if (db.update("UPDATE knowledge_point SET title=?,enabled=? WHERE id=?",e.title(),e.enabled(),point)!=1) {
            throw missing();
        }
        audit(actor,"EDIT_POINT",point,e.title());
        return Map.of("id",point.toString());
    }

    private void validate(Draft d) {
        if (d==null || d.stableCode()==null || !d.stableCode().matches("[a-zA-Z0-9_-]{1,64}")) throw invalid("业务编号无效");
        text(d.stem(),4000,"题干");
        text(d.expected(),4000,"答案");
        text(d.sourceNote(),255,"来源");
        text(d.explanation(),4000,"解析");
        if (d.difficulty()<1 || d.difficulty()>5 || d.syllabusYear()!=2027) throw invalid("难度须为 1～5，当前题库年度为 2027");
        if (d.steps()==null || d.steps().size()<2 || d.steps().size()>20) throw invalid("请提供 2～20 步推导");
        d.steps().forEach(s->text(s,2000,"步骤"));
        if (d.primaryPointId()==null || !d.primaryPointId().matches("[1-9][0-9]{0,17}") ||
            !List.of(d.primaryPointId()).equals(d.pointIds())) throw invalid("请指定一个主知识点");
        var subjects=db.queryForList("""
                SELECT p.subject FROM knowledge_point p JOIN knowledge_point c ON p.parent_id=c.id
                WHERE p.id=? AND p.enabled AND c.enabled
                """,String.class,d.primaryPointId());
        if (subjects.isEmpty()) throw invalid("知识点不存在或已停用");
        if (d.exams()==null || d.exams().isEmpty() || new HashSet<>(d.exams()).size()!=d.exams().size()
                || d.exams().stream().anyMatch(x->x==null || !x.matches("MATH_[123]"))
                || (subjects.get(0).equals("PROBABILITY_STATS") && d.exams().contains("MATH_2")))
            throw invalid("适用考类无效");
        if (d.kind()==null || !d.kind().equals(d.rule())) throw invalid("判分规则与题型不符");
        Grading.grade(d.kind(),d.expected(),d.expected());
        if ("SINGLE".equals(d.kind())) {
            if (d.options()==null || d.options().size()!=4) throw invalid("单选题需要四个选项");
            Set<String> seen=new HashSet<>();
            for (int i=0;i<4;i++) {
                Option option=d.options().get(i);
                if (option==null || !"ABCD".substring(i,i+1).equals(option.id())) throw invalid("选项须按 A 到 D 排列");
                text(option.text(),1000,"选项");
                if (!seen.add(option.text().strip())) throw invalid("选项不能重复");
            }
        } else if (d.options()!=null && !d.options().isEmpty()) throw invalid("此题型不应包含选项");
    }

    Version draft(long user,Draft d) {
        validate(d);
        db.update("INSERT INTO question(stable_code) VALUES(?) ON DUPLICATE KEY UPDATE id=id",d.stableCode());
        long question=db.queryForObject("SELECT id FROM question WHERE stable_code=? FOR UPDATE",Long.class,d.stableCode());
        int number=db.queryForObject("SELECT COALESCE(MAX(version_no),0)+1 FROM question_version WHERE question_id=?",Integer.class,question);
        db.update("""
                INSERT INTO question_version(question_id,version_no,status,kind,difficulty,stem,options_json,
                primary_point_id,syllabus_year,source_note,author_id) VALUES(?,?,'DRAFT',?,?,?,?,?,?,?,?)
                """,question,number,d.kind(),d.difficulty(),d.stem(),codec.json(d.options()==null?List.of():d.options()),
                d.primaryPointId(),d.syllabusYear(),d.sourceNote(),user);
        long version=id();
        for (String exam:d.exams()) db.update("INSERT INTO version_exam VALUES(?,?)",version,exam);
        db.update("INSERT INTO solution VALUES(?,?,?,?)",version,d.expected(),codec.json(d.steps()),d.explanation());
        audit(user,"CREATE_DRAFT",version,d.stableCode());
        return version(version);
    }

    private static final String SELECT = """
            SELECT v.id,v.question_id,v.version_no,q.revision,v.status,q.stable_code,v.kind,v.difficulty,v.stem,
                   v.options_json,v.primary_point_id,v.syllabus_year,v.source_note,s.expected,s.steps_json,s.explanation,
                   (SELECT GROUP_CONCAT(exam ORDER BY exam) FROM version_exam WHERE version_id=v.id) exams
            FROM question_version v JOIN solution s ON s.version_id=v.id JOIN question q ON q.id=v.question_id
            """;

    private List<Version> versions(String where,Object... args) {
        return db.query(SELECT+where,(r,n)->{
            String point=r.getString("primary_point_id");
            String kind=r.getString("kind");
            Draft d=new Draft(r.getString("stable_code"),kind,r.getInt("difficulty"),r.getString("stem"),
                    List.of(codec.read(r.getString("options_json"),Option[].class)),
                    List.of(r.getString("exams").split(",")),r.getInt("syllabus_year"),List.of(point),point,kind,
                    r.getString("expected"),List.of(codec.read(r.getString("steps_json"),String[].class)),
                    r.getString("explanation"),r.getString("source_note"));
            return new Version(r.getString(1),r.getString(2),r.getInt(3),r.getLong(4),r.getString(5),d);
        },args);
    }

    private Version version(long id) {
        return versions(" WHERE v.id=?",id).stream().findFirst().orElseThrow(Bank::missing);
    }

    Page page(Long question,String state,long cursor,int limit) {
        if (limit<1 || limit>100) throw invalid("分页数量无效");
        var list=versions(" WHERE (? IS NULL OR q.id=?) AND (? IS NULL OR v.status=?) AND v.id<? ORDER BY v.id DESC LIMIT ?",
                question,question,state,state,cursor,limit+1);
        return new Page(list.stream().limit(limit).toList(),list.size()>limit?list.get(limit-1).versionId():null);
    }

    Object decide(long user,long target,String action,Decision decision) {
        text(decision.reason(),255,"审核理由");
        boolean retire=action.equals("retire");
        long q=retire?target:Long.parseLong(version(target).questionId());
        var locks=db.queryForList("SELECT revision FROM question WHERE id=? FOR UPDATE",Long.class,q);
        if (locks.isEmpty() || locks.get(0)!=decision.revision()) throw conflict();
        boolean publish=action.equals("publish");
        if (publish) validate(version(target).content());
        if (publish || retire) {
            int previous=db.update("UPDATE question_version SET status='ARCHIVED' WHERE question_id=? AND status='PUBLISHED'",q);
            if (retire && previous==0) throw conflict();
            db.update("UPDATE question SET current_version_id=? WHERE id=?",retire?null:Long.valueOf(target),q);
        }
        if (!retire && db.update("UPDATE question_version SET status=? WHERE id=? AND status='DRAFT'",
                publish?"PUBLISHED":"REJECTED",target)!=1) throw conflict();
        db.update("UPDATE question SET revision=revision+1 WHERE id=?",q);
        audit(user,action,target,decision.reason());
        return retire?Map.of("accepted",true):version(target);
    }

    Batch preview(long actor,Import input) {
        if (!"1".equals(input.schemaVersion()) || input.rows()==null || input.rows().isEmpty() || input.rows().size()>200)
            throw invalid("批次版本应为 1，每次导入 1～200 题");
        Set<String> seen=new HashSet<>();
        var errors=new ArrayList<RowError>();
        int i=0;
        for (Draft item:input.rows()) {
            i++;
            try {
                validate(item);
                if (!seen.add(item.stableCode())) throw invalid("批内编号重复");
            } catch (Api.Failure e) { errors.add(new RowError(i,"content",e.getMessage())); }
        }
        String state=errors.isEmpty()?"VALID":"INVALID";
        db.update("INSERT INTO import_batch(admin_id,rows_json,state,expires_at) VALUES(?,?,?,UTC_TIMESTAMP(3)+INTERVAL 1 HOUR)",
                actor,codec.json(input.rows()),state);
        return new Batch(Long.toString(id()),state,i,errors);
    }

    Batch commit(long actor,long batch) {
        if (db.update("""
                UPDATE import_batch SET state='COMMITTED' WHERE id=? AND admin_id=?
                AND state='VALID' AND expires_at>UTC_TIMESTAMP(3)
                """,batch,actor)!=1) throw conflict();
        var rows=codec.read(db.queryForObject("SELECT rows_json FROM import_batch WHERE id=?",String.class,batch),Draft[].class);
        for (Draft row:rows) draft(actor,row);
        return new Batch(Long.toString(batch),"COMMITTED",rows.length,List.of());
    }
}
