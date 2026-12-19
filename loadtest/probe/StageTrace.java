package cn.matharena.perf;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.core.annotation.Order;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.*;

// 仅编译进隔离诊断镜像。所有时间差以单调时钟计，输出微秒，嵌套区间由分析端处理。
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class StageTrace implements Filter {
    private static final ThreadLocal<Span> current=new ThreadLocal<>();
    private static final ConcurrentLinkedQueue<String> lines=new ConcurrentLinkedQueue<>();
    private static final AtomicInteger writers=new AtomicInteger();
    private static final class Span {
        final long start=System.nanoTime();
        final long epoch=System.currentTimeMillis();
        final String tag;
        final StringBuilder marks=new StringBuilder();
        long wait, beforeTx, held, queue;
        int calls;
        Span(String tag){this.tag=tag;}
    }
    public static void acquired(long ns){
        var s=current.get();
        if(s!=null){s.wait+=ns;s.calls++;}
    }
    public static void released(long ms){
        var s=current.get();
        if(s!=null)s.held+=ms;
    }
    public static void mark(String name){
        var s=current.get();
        if(s!=null)s.marks.append(',').append(name).append('=').append((System.nanoTime()-s.start)/1000);
    }
    public static void command(){
        var s=current.get();
        if(s!=null){s.beforeTx=s.wait;mark("command");}
    }
    public static void tx(){
        if(current.get()==null)return;
        mark("tx");
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
            public void beforeCompletion(){mark("before");}
            public void afterCommit(){mark("commit");}
            public void afterCompletion(int status){mark("completed");}
        });
    }
    public static void sqlError(Throwable e){
        if(e instanceof java.sql.SQLException x)
            lines.add("SQLERR,"+System.currentTimeMillis()+","+x.getSQLState()+","+x.getErrorCode());
    }
    static void end(){
        var s=current.get();
        mark("end");
        current.remove();
        lines.add("SPAN,"+s.epoch+","+s.tag+","+s.calls+","+s.wait/1000+","+s.beforeTx/1000+","+s.held+","+s.queue/1000+s.marks);
    }
    // 不在持有业务锁时写标准输出。随原有 50 ms 采样批量排出。
    public static void drain(){
        for(String line;(line=lines.poll())!=null;)System.out.println(line);
    }
    public static Runnable push(Runnable task){
        var parent=current.get();
        var tag=parent==null?"push":"push-"+parent.tag;
        long queued=System.nanoTime();
        return ()->{
            Span s=new Span(tag);
            s.queue=s.start-queued;
            current.set(s);
            try {task.run();} finally {end();}
        };
    }
    public static void begin(String tag){current.set(new Span(tag));}
    public static void done(){end();}
    public void doFilter(ServletRequest req,ServletResponse res,FilterChain chain) throws IOException,ServletException {
        var r=(HttpServletRequest)req;
        String tag=r.getHeader("X-Perf-Step");
        if(tag==null||!tag.matches("[1-3]-(answer[1-5]|replay|finish)-[0-9]{1,4}")){
            chain.doFilter(req,res);return;
        }
        begin(tag);
        mark("active"+writers.incrementAndGet());
        try {chain.doFilter(req,res);}
        finally {writers.decrementAndGet();end();}
    }
}
