package cn.matharena.realtime;

import cn.matharena.duel.*;
import cn.matharena.identity.Identity.Principal;
import cn.matharena.matching.Matching;
import cn.matharena.shared.Api.Failure;
import com.fasterxml.jackson.databind.*;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.*;
import io.netty.handler.codec.http.websocketx.*;
import io.netty.handler.timeout.*;
import io.netty.util.concurrent.DefaultEventExecutorGroup;
import io.netty.util.concurrent.RejectedExecutionHandlers;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="ma.bootstrap-admin",havingValue="false",matchIfMissing=true)
class NettyGateway implements SmartLifecycle {
    private final SocketTickets tickets;
    private final SocketHub hub;
    private final RoomService rooms;
    private final RoomViews views;
    private final Matching matching;
    private final ObjectMapper json;
    private final Set<String> origins;
    private final NioEventLoopGroup boss=new NioEventLoopGroup(1),io=new NioEventLoopGroup(2);
    private final DefaultEventExecutorGroup business=new DefaultEventExecutorGroup(6,
            new io.netty.util.concurrent.DefaultThreadFactory("duel-work"),256,RejectedExecutionHandlers.reject());
    private volatile Channel server;

    NettyGateway(SocketTickets tickets,SocketHub hub,RoomService rooms,RoomViews views,Matching matching,
                 ObjectMapper json,@Value("${ma.port}") int port,@Value("${ma.cookie-secure}") boolean secure) {
        this.tickets=tickets; this.hub=hub; this.rooms=rooms; this.views=views; this.matching=matching; this.json=json;
        String scheme=secure?"https://":"http://";
        origins=Set.of(scheme+"127.0.0.1:"+port,scheme+"localhost:"+port);
    }
    public void start() {
        server=new ServerBootstrap().group(boss,io).channel(NioServerSocketChannel.class)
            .childOption(ChannelOption.WRITE_BUFFER_WATER_MARK,new WriteBufferWaterMark(32768,65536))
            .childHandler(new ChannelInitializer<SocketChannel>() {
                protected void initChannel(SocketChannel ch) {
                    ch.pipeline().addLast(new IdleStateHandler(35,0,0),new HttpServerCodec(),new HttpObjectAggregator(8192),
                            new OriginGate(),new WebSocketServerProtocolHandler("/ws","ma.v1",false,8192),new Budget())
                            .addLast(business,new Connection());
                }
            }).bind(8081).syncUninterruptibly().channel();
    }
    public boolean isRunning() { return server!=null && server.isActive(); }
    public void stop() {
        if(server!=null) server.close().syncUninterruptibly();
        boss.shutdownGracefully(); io.shutdownGracefully(); business.shutdownGracefully();
    }
    private class OriginGate extends SimpleChannelInboundHandler<FullHttpRequest> {
        protected void channelRead0(ChannelHandlerContext ctx,FullHttpRequest req) {
            String origin=req.headers().get(HttpHeaderNames.ORIGIN,"");
            if (!origins.contains(origin) || !"/ws".equals(req.uri()) ||
                !"ma.v1".equals(req.headers().get(HttpHeaderNames.SEC_WEBSOCKET_PROTOCOL))) {
                ctx.writeAndFlush(new DefaultFullHttpResponse(HttpVersion.HTTP_1_1,HttpResponseStatus.FORBIDDEN))
                        .addListener(ChannelFutureListener.CLOSE);
                return;
            }
            ctx.fireChannelRead(req.retain());
        }
    }
    private static class Budget extends SimpleChannelInboundHandler<WebSocketFrame> {
        private long second;
        private int count;
        protected void channelRead0(ChannelHandlerContext ctx,WebSocketFrame frame) {
            long now=System.nanoTime()/1_000_000_000L;
            if(now!=second){ second=now; count=0; }
            if (++count>20 || !(frame instanceof TextWebSocketFrame) || !frame.isFinalFragment()) {ctx.close(); return;}
            ctx.fireChannelRead(frame.retain());
        }
    }
    // 每个 pipeline 固定使用一个业务执行器，同一连接串行，EventLoop 不读数据库。
    private class Connection extends SimpleChannelInboundHandler<TextWebSocketFrame> {
        private volatile Principal user;
        @Override public void userEventTriggered(ChannelHandlerContext ctx,Object event) {
            if (event instanceof IdleStateEvent) ctx.close();
            if (event instanceof WebSocketServerProtocolHandler.HandshakeComplete)
                ctx.channel().eventLoop().schedule(()->{ if(user==null) ctx.close(); },5,TimeUnit.SECONDS);
        }
        protected void channelRead0(ChannelHandlerContext ctx,TextWebSocketFrame msg) {
            var ch=ctx.channel();
            String request=null;
            try {
                JsonNode f=json.readTree(msg.text());
                request=f.path("requestId").asText("");
                String type=f.path("type").asText();
                JsonNode payload=f.path("payload");
                if (!request.matches("[a-zA-Z0-9_-]{1,64}") || f.path("v").asInt()!=1 || !payload.isObject()) throw invalid();
                var names=f.fieldNames();
                while(names.hasNext()) if(!Set.of("v","type","requestId","attemptId","ticketId","payload").contains(names.next())) throw invalid();
                if(user==null) {
                    if (!"AUTH".equals(type) || payload.size()!=1) throw invalid();
                    user=tickets.consume(payload.path("ticket").asText());
                    hub.bind(ch,user);
                    tickets.verify(user);
                    var expiry=ch.eventLoop().schedule(()->ch.close(),15,TimeUnit.MINUTES);
                    ch.closeFuture().addListener(done->expiry.cancel(false));
                    hub.send(ch,"AUTH_OK",request,Map.of("connectionId",ch.id().asShortText(),"heartbeatSeconds",10,
                            "expiresAt",Instant.now().plusSeconds(900)));
                    return;
                }
                if(!hub.current(ch,user)) { ctx.close(); return; }
                tickets.verify(user);
                if ("PING".equals(type)) {
                    if(payload.size()>1 || (payload.size()==1&&!payload.has("echo"))) throw invalid();
                    hub.send(ch,"PONG",request,Map.of("echo",payload.path("echo").asText("")));
                    return;
                }
                if ("SUBSCRIBE".equals(type)) {
                    if(payload.size()>1 || payload.size()==1&&!payload.has("lastRevision") || f.has("ticketId")==f.has("attemptId")) throw invalid();
                    if(f.has("ticketId")) hub.send(ch,"TICKET_CHANGED",request,matching.status(user.userId(),id(f,"ticketId")));
                    else hub.send(ch,"SNAPSHOT",request,views.progress(user.userId(),id(f,"attemptId")));
                } else if("READY".equals(type) && payload.isEmpty() && !f.has("ticketId")) {
                    long room=id(f,"attemptId");
                    rooms.ready(user.userId(),room);
                    hub.send(ch,"SNAPSHOT",request,views.progress(user.userId(),room));
                } else throw invalid();
            } catch(Failure e) {
                hub.send(ch,"ERROR",request!=null && request.matches("[a-zA-Z0-9_-]{1,64}")?request:null,
                        Map.of("code",e.code,"message",e.getMessage(),"retryable",e.status>=500));
                if(user==null || e.status==401) ctx.close();
            } catch(Exception e) { ctx.close(); }
        }
        private long id(JsonNode frame,String key) {
            String id=frame.path(key).asText();
            if(!id.matches("[1-9][0-9]{0,17}")) throw invalid();
            return Long.parseLong(id);
        }
        private Failure invalid() { return new Failure(400,"INVALID_FRAME","无效的实时消息"); }
        @Override public void exceptionCaught(ChannelHandlerContext ctx,Throwable cause) { ctx.close(); }
    }
}
