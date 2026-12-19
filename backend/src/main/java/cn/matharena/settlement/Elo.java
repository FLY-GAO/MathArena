package cn.matharena.settlement;

import java.math.*;

public final class Elo {
    private Elo() {}
    public static int delta(int a,int b,String result) {
        double score=switch(result) {
            case "WIN" -> 1;
            case "LOSS" -> 0;
            case "DRAW" -> .5;
            default -> throw new IllegalArgumentException("Unknown outcome");
        };
        double expected=1/(1+Math.pow(10,(b-a)/400.0));
        return BigDecimal.valueOf(32*(score-expected)).setScale(0,RoundingMode.HALF_UP).intValueExact();
    }
}
