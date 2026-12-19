package cn.matharena.identity;

import java.time.*;
import java.util.UUID;
import cn.matharena.shared.Api.Failure;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IdentityTest {
    final String key = UUID.randomUUID().toString() + UUID.randomUUID();
    final Clock clock = Clock.fixed(Instant.parse("2026-12-31T15:59:59Z"), ZoneId.of("Asia/Shanghai"));
    final Tokens tokens = new Tokens(key, 900, clock);

    @Test void refreshIsNotAccess() {
        String refresh = tokens.sign(9, "a", "refresh", clock.instant().plusSeconds(60));
        assertEquals(9, tokens.read(refresh, "refresh").user());
        assertThrows(Failure.class, () -> tokens.read(refresh, "access"));
    }

    @Test void sharedParsersKeepTypesAndUsersSeparate() {
        java.util.stream.IntStream.range(1,65).parallel().forEach(id -> {
            String type=id%2==0?"access":"refresh";
            String token=tokens.sign(id,"sid-"+id,type,clock.instant().plusSeconds(60));
            assertEquals(new Tokens.Session(id,"sid-"+id),tokens.read(token,type));
            assertThrows(Failure.class,()->tokens.read(token,id%2==0?"refresh":"access"));
            assertThrows(Failure.class,()->tokens.read(token,"unknown"));
        });
    }

    @Test void expiredAccessCanBeDistinguished() {
        String access = tokens.sign(9, "a", "access", clock.instant().plusSeconds(2));
        var later = new Tokens(key, 900, Clock.offset(clock, Duration.ofSeconds(3)));
        assertEquals("ACCESS_EXPIRED", assertThrows(Failure.class, () -> later.read(access, "access")).code);
    }

    @Test void badTokensDoNotProduceServerErrors() {
        assertThrows(Failure.class, () -> tokens.read(null, "refresh"));
        assertThrows(Failure.class, () -> tokens.read("malformed", "access"));
    }

    @Test void streakUsesShanghaiBusinessDay() {
        LocalDate day = LocalDate.now(clock);
        LocalDate next = LocalDate.now(Clock.offset(clock, Duration.ofSeconds(1)));
        assertEquals(2, IdentityService.nextStreak(day, 1, next));
        assertEquals(1, IdentityService.nextStreak(null, 0, next));
        assertEquals(1, IdentityService.nextStreak(day.minusDays(1), 7, next));
    }
}
