package cn.matharena.bank;

import java.math.BigInteger;
import java.util.Set;
import cn.matharena.shared.Api.Failure;

public final class Grading {
    private Grading() {}

    private record Fraction(BigInteger n, BigInteger d) {}

    private static Fraction parse(String raw) {
        String s = raw.strip();
        if (!s.matches("[+-]?[0-9]{1,24}(?:\\.[0-9]{1,12}|/[+-]?[0-9]{1,24})?")) throw invalidNumber();
        String[] parts = s.split("/");
        BigInteger n = new BigInteger(parts[0].replace(".",""));
        BigInteger d = parts.length == 2 ? new BigInteger(parts[1]) :
                BigInteger.TEN.pow(s.contains(".") ? s.length()-1-s.indexOf('.') : 0);
        if (d.signum() == 0) throw invalidNumber();
        BigInteger divisor = n.gcd(d).multiply(BigInteger.valueOf(d.signum()));
        return new Fraction(n.divide(divisor), d.divide(divisor));
    }

    private static Failure invalidNumber() {
        return new Failure(422,"INVALID_NUMBER","请输入整数、有限小数或分数，分母不能为零");
    }

    public static String grade(String kind, String expected, String value) {
        if (value == null || value.isBlank() || value.length() > 4000) throw Bank.invalid("请填写有效答案");
        boolean correct;
        switch (kind) {
            case "SINGLE" -> {
                if (!Set.of("A","B","C","D").contains(value)) throw Bank.invalid("请选择给定选项");
                correct = expected.equals(value);
            }
            case "NUMERIC" -> correct = parse(expected).equals(parse(value));
            case "SUBJECTIVE" -> { return "SELF_REVIEW"; }
            default -> throw Bank.invalid("未知题型");
        }
        return correct ? "CORRECT" : "WRONG";
    }
}
