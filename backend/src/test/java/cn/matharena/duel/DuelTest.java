package cn.matharena.duel;

import cn.matharena.matching.Matching;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static cn.matharena.duel.Duel.*;

class DuelTest {
    final Instant start=Instant.parse("2026-12-15T00:00:00Z"), end=start.plusSeconds(600);

    @Test void deadlineIsExclusive() {
        assertFalse(accepts(start,end,start.minusMillis(1)));
        assertTrue(accepts(start,end,start));
        assertTrue(accepts(start,end,end.minusMillis(1)));
        assertFalse(accepts(start,end,end));
        assertFalse(accepts(start,end,end.plusMillis(1)));
    }
    @Test void rankByCountThenEffectiveMillis() {
        assertEquals(600000,elapsed(start,end,null,0,5));
        assertEquals(600000,elapsed(start,end,start.plusSeconds(2),4,5));
        assertEquals(2000,elapsed(start,end,start.plusSeconds(2),5,5));
        assertEquals("WIN",outcome(3,600000,2,2000));
        assertEquals("LOSS",outcome(3,600000,3,599999));
        assertEquals("DRAW",outcome(0,600000,0,600000));
    }
    @Test void mutualWindow() {
        assertEquals(80,Matching.window(9999));
        assertEquals(120,Matching.window(10000));
        assertEquals(400,Matching.window(120000));
    }
}
