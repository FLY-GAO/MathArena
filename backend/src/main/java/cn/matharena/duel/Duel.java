package cn.matharena.duel;

import java.time.*;
import cn.matharena.bank.Bank;

public final class Duel {
    private Duel() {}
    public static final long FIRST_ID=1_000_000_000_000L;
    public record Rule(String exam,int syllabusYear,String pointId,Integer count) {
        public int size() { return count==null?5:count; }
        public void validate() {
            if (exam==null || !exam.matches("MATH_[123]") || syllabusYear!=2027 ||
                size()<1 || size()>5 || (pointId!=null && !pointId.matches("[1-9][0-9]{0,17}")))
                throw Bank.invalid("请选择有效考类、考点和 1～5 题");
        }
        public String pool() { return exam+":2027:"+(pointId==null?"ALL":pointId)+":r1:"+size(); }
    }
    public record Changed(long room,String type) {}
    public record Matched(long user,long ticket,long room,long revision,Instant expiresAt) {}
    public record Room(long id,String mode,String state,Rule rule,int duration,long revision,Instant start,Instant due) {}
    record Player(long user,String name,boolean ready,Instant finish,int answered,int correct,Instant last) {}
    public static boolean accepts(Instant start,Instant due,Instant now) {
        return !now.isBefore(start) && now.isBefore(due);
    }
    public static long elapsed(Instant start,Instant due,Instant last,int answered,int total) {
        return Duration.between(start,answered==total?last:due).toMillis();
    }
    public static String outcome(int correct,long elapsed,int other,long theirTime) {
        int cmp=correct==other?Long.compare(theirTime,elapsed):Integer.compare(correct,other);
        return cmp==0?"DRAW":cmp>0?"WIN":"LOSS";
    }
}
