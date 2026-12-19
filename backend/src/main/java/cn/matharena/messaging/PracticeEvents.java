package cn.matharena.messaging;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PracticeEvents {
    private final JdbcTemplate db;
    public PracticeEvents(JdbcTemplate db) { this.db=db; }

    public void closed(long id) {
        db.update("""
            INSERT INTO outbox_event(event_id,event_type,attempt_id)
            SELECT UUID(),'PRACTICE_FINISHED',id FROM attempt WHERE id=? AND closed_at IS NOT NULL
            """,id);
    }
    @Transactional
    public void expire(long user) {
        var ids=db.queryForList("SELECT id FROM attempt WHERE active_user=? AND deadline_at<=UTC_TIMESTAMP(3) FOR UPDATE",Long.class,user);
        for(long id:ids) {
            db.update("UPDATE attempt SET closed_at=deadline_at,revision=revision+1 WHERE id=?",id);
            closed(id);
        }
    }
}
