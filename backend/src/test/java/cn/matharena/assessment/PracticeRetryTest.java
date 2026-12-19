package cn.matharena.assessment;

import cn.matharena.shared.Api;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import static org.junit.jupiter.api.Assertions.*;

class PracticeRetryTest {
    @Test void oneRetryAfterDatabaseRollback() {
        var calls=new AtomicInteger();
        var aborted=new CannotAcquireLockException("rollback",new SQLException("retry","40001",1213));
        var receipt=Api.ok("created");
        assertSame(receipt,PracticeController.createWithRetry(()->{
            if(calls.incrementAndGet()==1)throw aborted;
            return receipt;
        }));
        assertEquals(2,calls.get());
        calls.set(0);
        assertThrows(CannotAcquireLockException.class,()->PracticeController.createWithRetry(()->{
            calls.incrementAndGet();
            throw aborted;
        }));
        assertEquals(2,calls.get());
    }

    @Test void noRetryIfResultUnknown() {
        var calls=new AtomicInteger();
        assertThrows(DataAccessResourceFailureException.class,()->PracticeController.createWithRetry(()->{
            calls.incrementAndGet();
            throw new DataAccessResourceFailureException("lost connection",new SQLException("unknown","08006"));
        }));
        assertEquals(1,calls.get());
    }
}
