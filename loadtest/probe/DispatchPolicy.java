package cn.matharena.messaging;

import com.zaxxer.hikari.HikariDataSource;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.IntSupplier;
import javax.sql.DataSource;

// 只在领取事务之外调用。两个调度线程独立决定，不共享历史状态。
final class DispatchPolicy {
    record Permit(int limit, int pauses, int initialWaiters, int remainingWaiters) {}

    static Permit beforeClaim(DataSource source, int previous) {
        if (!(source instanceof HikariDataSource pool) || pool.getHikariPoolMXBean()==null)
            return new Permit(1,0,0,0);
        var stats=pool.getHikariPoolMXBean();
        return decide(previous,stats::getThreadsAwaitingConnection,
            () -> pool.getMaximumPoolSize()-stats.getActiveConnections(),
            () -> LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10)));
    }

    static Permit decide(int previous, IntSupplier waiting, IntSupplier spare, Runnable pause) {
        int initial=waiting.getAsInt(), left=initial, pauses=0;
        // 有排队时最多让出五个时间片，之后允许单条推进，避免持续流量饿死结算。
        while (left>0 && pauses<5 && !Thread.currentThread().isInterrupted()) {
            pause.run();
            pauses++;
            left=waiting.getAsInt();
        }
        // 连续四批非空才视为积压信号。需要至少三个可用名额，不能预留真实连接。
        int limit=previous>=4 && left==0 && spare.getAsInt()>=3 ? 2 : 1;
        return new Permit(limit,pauses,initial,left);
    }
}
