package cn.matharena.duel;

import cn.matharena.shared.Api;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static cn.matharena.duel.RoomRepository.*;
import static cn.matharena.duel.Duel.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProgressIsolationTest {
    @Test void oneSnapshotSeparateViewsAndNoSpectator() {
        var db=mock(JdbcTemplate.class);
        var rooms=mock(RoomRepository.class);
        var views=new RoomViews(rooms,db,null,null);
        var now=Instant.EPOCH;
        var room=new Room(10,"RANKED","RUNNING",new Rule("MATH_1",2027,null,5),600,7,now,now.plusSeconds(600));
        when(rooms.progress(10)).thenReturn(new Progress(room,now,List.of(
                new MemberProgress(1,"甲",true,false,List.of(2,3)),new MemberProgress(2,"乙",true,false,List.of(1)))));

        var result=views.progressForUsers(10,Set.of(1L,2L,3L));
        verify(rooms,times(1)).progress(10);
        verifyNoMoreInteractions(rooms,db);
        assertEquals(Set.of(1L,2L),result.keySet());
        assertEquals(List.of(2,3),((Map<?,?>)result.get(1L).get("me")).get("acceptedSlots"));
        assertEquals(List.of(1),((Map<?,?>)result.get(2L).get("me")).get("acceptedSlots"));
        assertEquals(Map.of("nickname","乙","answered",1,"ready",true,"finished",false),result.get(1L).get("opponent"));
        assertEquals(Map.of("nickname","甲","answered",2,"ready",true,"finished",false),result.get(2L).get("opponent"));
        assertThrows(Api.Failure.class,()->views.progress(3,10));
    }
}
