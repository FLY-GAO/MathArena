package cn.matharena.assessment;

import cn.matharena.identity.Identity.Principal;
import cn.matharena.shared.*;
import cn.matharena.duel.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.dao.DataAccessException;
import java.sql.SQLException;
import java.util.function.Supplier;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class PracticeController {
    private final PracticeService service;
    private final Commands commands;

    private final RoomRepository rooms;
    private final RoomService duel;
    private final RoomViews views;
    PracticeController(PracticeService service,Commands commands,RoomRepository rooms,RoomService duel,RoomViews views) {
        this.rooms=rooms; this.duel=duel; this.views=views;
        this.service=service;
        this.commands=commands;
    }

    @GetMapping("/active")
    Api<?> active(@AuthenticationPrincipal Principal p) {
        var seat=rooms.active(p.userId());
        return Api.ok(seat==null?service.active(p.userId()):seat);
    }

    @PostMapping("/practices")
    Api<?> create(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,
                  @RequestBody PracticeService.Practice req) {
        return createWithRetry(()->commands.run(p.userId(),key,"create",req,()->{
            rooms.checkFree(p.userId());
            return service.create(p.userId(),req);
        }));
    }

    // 只在整个 Commands 事务退出且数据库明确报告回滚时，使用原幂等键重跑一次。
    // 唯一键冲突、业务拒绝和提交结果未知的连接错误不在这里重试。
    static Api<?> createWithRetry(Supplier<Api<?>> create) {
        try { return create.get(); }
        catch(DataAccessException error) {
            if(!(error.getMostSpecificCause() instanceof SQLException sql)
                    || !"40001".equals(sql.getSQLState())) throw error;
            org.slf4j.LoggerFactory.getLogger(PracticeController.class)
                    .warn("Practice creation rolled back, retry once, vendorCode={}",sql.getErrorCode());
            return create.get();
        }
    }

    @GetMapping("/attempts/{id}")
    Api<?> snapshot(@AuthenticationPrincipal Principal p,@PathVariable long id) {
        if (id>=Duel.FIRST_ID) {
            duel.expire(id);
            return Api.ok(views.snapshot(p.userId(),id));
        }
        rooms.checkFree(p.userId());
        return Api.ok(service.snapshot(p.userId(),id,false));
    }

    @GetMapping("/attempts/{id}/result")
    Api<?> result(@AuthenticationPrincipal Principal p,@PathVariable long id) {
        if (id>=Duel.FIRST_ID) {
            duel.expire(id);
            return Api.ok(views.result(p.userId(),id));
        }
        rooms.checkFree(p.userId());
        return Api.ok(service.snapshot(p.userId(),id,true));
    }

    @PostMapping("/attempts/{id}/items/{slot}/answers")
    Api<?> answer(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,
                  @PathVariable long id,@PathVariable int slot,@RequestBody PracticeService.Answer req) {
        if (id>=Duel.FIRST_ID) {
            try {
                return commands.run(p.userId(),key,"duel-answer/"+id+"/"+slot,req,()->duel.answer(p.userId(),id,slot,req.value()));
            } catch (Api.Failure failure) {
                if (failure.status==410) duel.expire(id);
                throw failure;
            }
        }
        return commands.runGuarded(p.userId(),key,"answer/"+id+"/"+slot,req,
                ()->rooms.checkFree(p.userId()),()->service.answer(p.userId(),id,slot,req));
    }

    @PostMapping("/attempts/{id}/finish")
    Api<?> finish(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,@PathVariable long id) {
        if (id>=Duel.FIRST_ID)
            return commands.run(p.userId(),key,"duel-finish/"+id,id,()->duel.finish(p.userId(),id));
        return commands.run(p.userId(),key,"finish/"+id,id,()->service.finish(p.userId(),id));
    }

    @GetMapping("/me/history")
    Api<?> history(@AuthenticationPrincipal Principal p,@RequestParam(defaultValue="9223372036854775807") long cursor,
                   @RequestParam(defaultValue="20") int limit) {
        return Api.ok(service.history(p.userId(),cursor,limit));
    }
}
