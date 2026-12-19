package cn.matharena.settlement;
import cn.matharena.ranking.Boards;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EloTest {
    @Test void rating() {
        assertEquals(16,Elo.delta(1200,1200,"WIN"));
        assertEquals(-16,Elo.delta(1200,1200,"LOSS"));
        assertEquals(0,Elo.delta(1200,1200,"DRAW"));
        assertEquals(29,Elo.delta(1000,1400,"WIN"));
        assertEquals(-13,Elo.delta(1400,1000,"DRAW"));
    }
    @Test void calendarBoundaries() {
        assertEquals(LocalDate.of(2025,12,29),Boards.first(LocalDate.of(2026,1,1),"WEEK"));
        assertEquals(LocalDate.of(2026,1,1),Boards.first(LocalDate.of(2026,1,1),"MONTH"));
        assertEquals(LocalDate.of(2026,1,5),Boards.first(LocalDate.of(2026,1,5),"WEEK"));
    }
}
