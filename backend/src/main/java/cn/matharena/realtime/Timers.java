package cn.matharena.realtime;

import cn.matharena.duel.RoomService;
import cn.matharena.matching.Matching;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name="ma.bootstrap-admin",havingValue="false",matchIfMissing=true)
class Timers {
    private final Matching matching;
    private final RoomService rooms;
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(Timers.class);
    Timers(Matching matching,RoomService rooms) { this.matching=matching; this.rooms=rooms; }

    @Scheduled(fixedDelay=300)
    void closeDue() { rooms.sweep(); }
    @Scheduled(fixedDelay=500)
    void clean() { matching.sweep(); }
    @Scheduled(fixedDelay=500)
    void match() {
        try { matching.match(); }
        catch (RuntimeException e) { log.warn("Matching retry after {}",e.getClass().getSimpleName()); }
    }
}
