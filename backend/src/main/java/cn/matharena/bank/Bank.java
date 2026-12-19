package cn.matharena.bank;

import java.util.List;
import cn.matharena.shared.Api.Failure;

public final class Bank {
    private Bank() {}

    public record Point(String id, String parentId, String subject, String code, String title, boolean enabled) {}
    public record Option(String id, String text) {}
    // 仅允许此结构进入公共缓存。标准答案不属于题面。
    public record Paper(String versionId, String kind, int difficulty, String stem, List<Option> options, List<String> pointIds) {}
    public record Preview(String questionId, Paper current, boolean favorite) {}
    public record Solution(String expected, List<String> steps, String explanation) {}
    public record Filter(String exam, int syllabusYear, String pointId, String chapterId,
                         String subject, Integer difficulty, String kind) {}
    public record Ref(String questionId, String versionId, boolean favorite) {}
    public record Draft(String stableCode, String kind, int difficulty, String stem, List<Option> options,
                        List<String> exams, int syllabusYear, List<String> pointIds, String primaryPointId,
                        String rule, String expected, List<String> steps, String explanation, String sourceNote) {}
    public record Version(String versionId, String questionId, int versionNo, long revision, String status, Draft content) {}
    public static Failure invalid(String message) { return new Failure(422,"VALIDATION_FAILED",message); }
    public static Failure missing() { return new Failure(404,"NOT_FOUND","记录不存在或不可用"); }
    public static Failure conflict() { return new Failure(409,"REVISION_CONFLICT","内容已变化，请刷新后重试"); }
}
