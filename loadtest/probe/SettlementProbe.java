package cn.matharena.perf;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.core.annotation.Order;
import org.springframework.core.Ordered;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ConcurrentLinkedQueue;

// 只在隔离镜像启用。各批次不重叠，最后一个交卷请求退出过滤器才解除暂停。
@Component
@Order(Ordered.HIGHEST_PRECEDENCE+1)
public final class SettlementProbe implements Filter {
    public static final String mode=System.getenv("MA_C2_MODE");
    private static final AtomicInteger practice=new AtomicInteger(),duel=new AtomicInteger();
    private static volatile boolean paused;
    private static final ConcurrentLinkedQueue<String> log=new ConcurrentLinkedQueue<>();
    public static boolean hold(){return paused;}
    public void doFilter(ServletRequest req,ServletResponse res,FilterChain chain) throws IOException,ServletException {
        var r=(HttpServletRequest)req;
        if(!"delay".equals(mode)||!r.getRequestURI().endsWith("/finish")){
            chain.doFilter(req,res);return;
        }
        boolean arena=r.getHeader("X-Perf-Step")!=null;
        paused=true;
        try {chain.doFilter(req,res);}
        finally {
            if((arena?duel:practice).incrementAndGet()%(arena?256:160)==0){
                log.add("GATE,"+System.currentTimeMillis()+","+(arena?"duel":"practice"));
                paused=false;
            }
        }
    }
    public static void pub(long id,long start,long claimed,long send,long confirm,int changed){
        long end=System.nanoTime();
        log.add("PUB,"+id+","+System.currentTimeMillis()+","+(claimed-start)+","+(confirm-send)+","+(end-confirm)+","+changed);
    }
    public static void consume(String id,long start){
        long end=System.nanoTime();
        log.add("CON,"+id+","+System.currentTimeMillis()+","+(end-start));
    }
    public static void flush(){for(String line;(line=log.poll())!=null;)System.out.println(line);}
    public static void queue(int pending,long age,int unsent,int ready){
        if(pending==0)return;
        long epoch=System.currentTimeMillis();
        int unacked=-1;
        try {
            var conn=java.net.URI.create("http://rabbit:15692/metrics/per-object").toURL().openConnection();
            conn.setConnectTimeout(200);conn.setReadTimeout(300);
            try(var reader=new java.io.BufferedReader(new java.io.InputStreamReader(conn.getInputStream()))){
                for(String line;(line=reader.readLine())!=null;){
                    if(line.startsWith("rabbitmq_queue_messages_unacked{")&&line.contains("queue=\"ma.settlement\""))
                        unacked=(int)Double.parseDouble(line.substring(line.lastIndexOf(' ')+1));
                }
            }
        }catch(Exception ignored){unacked=-1;}
        log.add("BACK,"+epoch+","+pending+","+age+","+unsent+","+ready+","+unacked);
    }
}
