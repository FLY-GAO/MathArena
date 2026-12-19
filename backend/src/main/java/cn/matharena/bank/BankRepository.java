package cn.matharena.bank;

import static cn.matharena.bank.Bank.*;
import cn.matharena.shared.Commands;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BankRepository {
    private final JdbcTemplate db;
    private final Commands codec;
    private final NamedParameterJdbcTemplate named;

    BankRepository(JdbcTemplate db, Commands codec) {
        this.db = db;
        this.codec = codec;
        this.named = new NamedParameterJdbcTemplate(db);
    }

    private static final String CATALOG = """
            FROM question q JOIN question_version v ON v.id=q.current_version_id
            JOIN knowledge_point p ON p.id=v.primary_point_id
            JOIN knowledge_point c ON c.id=p.parent_id
            LEFT JOIN favorite f ON f.question_id=q.id AND f.user_id=:user
            WHERE v.status='PUBLISHED' AND p.enabled AND c.enabled
            """;

    public List<Ref> select(long user, Filter filter, boolean favorites, Collection<Long> ids,
                            long cursor, int size, boolean random, boolean lock) {
        StringBuilder sql = new StringBuilder("SELECT q.id,v.id,f.user_id IS NOT NULL ").append(CATALOG);
        Map<String,Object> args = new HashMap<>();
        args.put("user",user);
        if (filter != null) {
            if (filter.exam()==null || !filter.exam().matches("MATH_[123]")) throw invalid("请选择考类");
            sql.append(" AND v.syllabus_year=:year AND EXISTS (SELECT 1 FROM version_exam e WHERE e.version_id=v.id AND e.exam=:exam)");
            args.put("year",filter.syllabusYear());
            args.put("exam",filter.exam());
            add(sql,args,"p.subject","subject",filter.subject());
            add(sql,args,"p.id","point",filter.pointId());
            add(sql,args,"c.id","chapter",filter.chapterId());
            add(sql,args,"v.difficulty","difficulty",filter.difficulty());
            add(sql,args,"v.kind","kind",filter.kind());
        }
        if (favorites) sql.append(" AND f.user_id IS NOT NULL");
        if (ids != null) {
            sql.append(" AND q.id IN (:ids)");
            args.put("ids",ids);
        }
        sql.append(" AND q.id>:cursor ORDER BY q.id");
        args.put("cursor",cursor);
        if (!random) {
            sql.append(" LIMIT :size");
            args.put("size",size);
        }
        if (lock) sql.append(" FOR SHARE OF q, v, p, c");
        var rows = named.query(sql.toString(),args,(rs,i)->new Ref(rs.getString(1),rs.getString(2),rs.getBoolean(3)));
        if (random) Collections.shuffle(rows);
        return rows.subList(0, Math.min(rows.size(),size));
    }

    private void add(StringBuilder sql, Map<String,Object> args, String column, String key, Object value) {
        if (value != null) {
            if ((key.equals("point") || key.equals("chapter")) && !value.toString().matches("[1-9][0-9]{0,17}"))
                throw invalid("知识点编号无效");
            sql.append(" AND ").append(column).append("=:").append(key);
            args.put(key,value);
        }
    }

    public List<Point> points(boolean admin) {
        return db.query("""
                SELECT p.id,p.parent_id,p.subject,p.code,p.title,p.enabled FROM knowledge_point p
                LEFT JOIN knowledge_point c ON p.parent_id=c.id
                WHERE ? OR (p.enabled AND (p.parent_id IS NULL OR c.enabled)) ORDER BY p.id
                """,(r,i)->new Point(r.getString(1),r.getString(2),r.getString(3),
                    r.getString(4),r.getString(5),r.getBoolean(6)),admin);
    }

    Paper load(String id) {
        return db.query("SELECT id,kind,difficulty,stem,options_json,primary_point_id FROM question_version WHERE id=?",
                (r,i)->new Paper(r.getString(1),r.getString(2),r.getInt(3),r.getString(4),
                    List.of(codec.read(r.getString(5),Option[].class)),List.of(r.getString(6))),id)
                .stream().findFirst().orElseThrow(Bank::missing);
    }

    public Solution solution(String id) {
        return db.queryForObject("SELECT expected,steps_json,explanation FROM solution WHERE version_id=?",
                (r,i)->new Solution(r.getString(1),List.of(codec.read(r.getString(2), String[].class)),r.getString(3)),id);
    }

    void favorite(long user, long id, boolean star) {
        if (star) {
            if (select(user,null,false,List.of(id),0,1,false,false).isEmpty()) throw missing();
            db.update("INSERT INTO favorite(user_id,question_id) VALUES(?,?) ON DUPLICATE KEY UPDATE user_id=user_id",user,id);
        } else db.update("DELETE FROM favorite WHERE user_id=? AND question_id=?",user,id);
    }
}
