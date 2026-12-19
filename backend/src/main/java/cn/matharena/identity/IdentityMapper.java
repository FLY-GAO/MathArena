package cn.matharena.identity;

import cn.matharena.identity.Identity.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface IdentityMapper {
    String ACCOUNT = "SELECT id,password_hash,nickname,role,auth_epoch,last_checkin_day,streak FROM account WHERE status='ACTIVE' AND ";

    @Select(ACCOUNT + "login_key=#{login}")
    Account byLogin(String login);

    @Select(ACCOUNT + "id=#{id}")
    Account byId(long id);

    @Select(ACCOUNT + "id=#{id} FOR UPDATE")
    Account lock(long id);

    @Insert("INSERT INTO account(login_key,password_hash,nickname,role) VALUES(#{login},#{hash},#{nickname},#{role})")
    void create(String login, String hash, String nickname, Role role);

    @Insert("""
        INSERT INTO login_session(id,user_id,refresh_digest,expires_at,auth_epoch)
        VALUES(#{sid},#{user},#{digest},#{expires},#{epoch})
        """)
    void session(String sid, long user, byte[] digest, LocalDateTime expires, long epoch);

    @Select("""
        SELECT a.role FROM login_session s JOIN account a ON s.user_id=a.id
        WHERE s.id=#{sid} AND a.id=#{user} AND s.revoked_at IS NULL
        AND s.expires_at>UTC_TIMESTAMP(3) AND a.status='ACTIVE' AND s.auth_epoch=a.auth_epoch
        """)
    Role active(String sid, long user);

    @Update("""
        UPDATE login_session SET refresh_digest=#{next}, rotation=rotation+1, expires_at=#{expires}
        WHERE id=#{sid} AND user_id=#{user} AND refresh_digest=#{old}
        AND revoked_at IS NULL AND expires_at>UTC_TIMESTAMP(3)
        """)
    int rotate(String sid, long user, byte[] old, byte[] next, LocalDateTime expires);

    @Update("UPDATE login_session SET revoked_at=UTC_TIMESTAMP(3) WHERE id=#{sid} AND user_id=#{user} AND revoked_at IS NULL")
    void revoke(String sid, long user);

    @Update("UPDATE account SET nickname=#{name} WHERE id=#{user}")
    void nickname(long user, String name);

    @Select("SELECT exam,target_score,daily_count,exam_day FROM study_goal WHERE user_id=#{user}")
    Goal goal(long user);

    @Insert("""
        INSERT INTO study_goal(user_id,exam,target_score,daily_count,exam_day)
        VALUES(#{user},#{goal.exam},#{goal.targetScore},#{goal.dailyCount},#{goal.examDay})
        ON DUPLICATE KEY UPDATE exam=#{goal.exam},target_score=#{goal.targetScore},
        daily_count=#{goal.dailyCount},exam_day=#{goal.examDay},revision=revision+1
        """)
    void saveGoal(long user, Goal goal);

    @Insert("INSERT INTO checkin(user_id,study_day,streak_after) VALUES(#{user},#{day},#{streak})")
    void checkin(long user, LocalDate day, int streak);

    @Update("UPDATE account SET last_checkin_day=#{day},streak=#{streak} WHERE id=#{user}")
    void streak(long user, LocalDate day, int streak);

    @Select("SELECT study_day,streak_after FROM checkin WHERE user_id=#{user} AND study_day BETWEEN #{start} AND #{end} ORDER BY study_day")
    List<Checkin> calendar(long user, LocalDate start, LocalDate end);

    @Update("UPDATE board_revision SET revision=revision+1 WHERE id=1")
    void invalidateBoard();

    @Select("SELECT count(*) FROM account WHERE role='STUDENT'")
    long students();

    @Insert("""
        INSERT INTO audit_log(actor_id,action,target_type,target_id,trace_id)
        VALUES(#{user},#{action},'ACCOUNT',#{user},#{traceId})
        """)
    void audit(long user, String action, String traceId);
}
