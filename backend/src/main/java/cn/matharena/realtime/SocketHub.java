package cn.matharena.realtime;

import cn.matharena.duel.Duel.*;
import cn.matharena.duel.RoomViews;
import cn.matharena.identity.Identity.Principal;
import cn.matharena.identity.IdentityService.Logout;
import cn.matharena.shared.Commands;
import io.netty.channel.*;
import io.netty.handler.codec.http.websocketx.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.stereotype.Component;

@Component
class SocketHub {
    private record Link(Channel channel,Principal principal) {}
    private final ConcurrentMap<Long,Link> links=new ConcurrentHashMap<>();
    private final RoomViews views;
    private final Commands codec;
    private final ThreadPoolExecutor push=new ThreadPoolExecutor(2,4,30,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(512),new ThreadPoolExecutor.AbortPolicy());
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(SocketHub.class);
    SocketHub(RoomViews views,Commands codec) { this.views=views; this.codec=codec; }

    void bind(Channel ch,Principal p) {
        var link=new Link(ch,p);
        var old=links.put(p.userId(),link);
        ch.closeFuture().addListener(f->links.remove(p.userId(),link));
        if(old!=null) old.channel().writeAndFlush(new CloseWebSocketFrame(4009,"replaced")).addListener(ChannelFutureListener.CLOSE);
    }
    boolean current(Channel ch,Principal p) {
        var link=links.get(p.userId());
        return link!=null && link.channel()==ch;
    }
    @EventListener
    public void logout(Logout event) {
        links.values().stream().filter(l->l.principal().sessionId().equals(event.sessionId())).forEach(l->l.channel().close());
    }
    void send(Channel ch,String type,String request,Map<String,?> data) {
        if (!ch.isActive()) return;
        if (!ch.isWritable()) { ch.close(); return; }
        var frame=new LinkedHashMap<String,Object>();
        frame.put("v",1); frame.put("type",type);
        if (request!=null) frame.put("requestId",request);
        for(String key:List.of("attemptId","revision","ticketId")) if (data.containsKey(key)) frame.put(key,data.get(key));
        frame.put("serverTime",Instant.now()); frame.put("payload",data);
        ch.writeAndFlush(new TextWebSocketFrame(codec.json(frame))).addListener(ChannelFutureListener.CLOSE_ON_FAILURE);
    }
    private void submit(Runnable task) {
        try { push.execute(()->{
            try { task.run(); }
            catch (RuntimeException e) { log.warn("Push failed: {}",e.getClass().getSimpleName()); }
        }); } catch(RejectedExecutionException e) { log.warn("Push queue full, client will resync"); }
    }
    // 提交后读取同一修订的两份个人快照，禁止把另一个人的题号列表转发出去。
    @TransactionalEventListener
    public void changed(Changed event) {
        submit(()->{
            views.progressForUsers(event.room(),links.keySet()).forEach((user,data)->{
                Link link=links.get(user);
                if (link!=null) {
                    String state=data.get("state").toString();
                    send(link.channel(),Set.of("FINISHED","CANCELLED").contains(state)?state:event.type(),null,data);
                }
            });
        });
    }
    @TransactionalEventListener
    public void matched(Matched event) {
        submit(()->{
            Link link=links.get(event.user());
            if(link!=null) send(link.channel(),"TICKET_CHANGED",null,Map.of("ticketId",""+event.ticket(),
                "attemptId",""+event.room(),"revision",event.revision(),"state","MATCHED","expiresAt",event.expiresAt()));
        });
    }
    @jakarta.annotation.PreDestroy
    void close() { push.shutdownNow(); }
}
