package cn.matharena.bank;

import cn.matharena.shared.Api.Failure;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GradingTest {
    @Test void rationalEquivalence() {
        for (String s : new String[]{"0.500", "2/4", "-1/-2", "+1/2"})
            assertEquals("CORRECT",Grading.grade("NUMERIC","1/2",s));
        assertEquals("WRONG",Grading.grade("NUMERIC","1/3","0.333333333333"));
        assertEquals("CORRECT",Grading.grade("NUMERIC","-1/2","1/-2"));
    }

    @Test void rejectMalformedValues() {
        for (String s : new String[]{"1/0","1e3","2+3"," ","1/","NaN","3".repeat(25)})
            assertThrows(Failure.class,()->Grading.grade("NUMERIC","1",s));
        assertThrows(Failure.class,()->Grading.grade("SINGLE","A","E"));
    }

    @Test void subjectiveNeverScored() {
        assertEquals("SELF_REVIEW",Grading.grade("SUBJECTIVE","证明","证明"));
    }
}
