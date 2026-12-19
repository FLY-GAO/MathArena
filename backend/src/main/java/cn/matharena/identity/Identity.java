package cn.matharena.identity;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;

public final class Identity {
    private Identity() {}

    public enum Role { STUDENT, ADMIN }
    public enum Exam { MATH_1, MATH_2, MATH_3 }

    public record Registration(
            @NotNull @Pattern(regexp="[a-zA-Z0-9_]{4,32}") String login,
            @NotBlank @Size(min=8,max=64) String password,
            @NotBlank @Size(max=40) String nickname) {}
    public record Credentials(@NotBlank @Size(max=32) String login, @NotBlank @Size(max=64) String password) {}
    public record Nickname(@NotBlank @Size(max=40) String nickname) {}
    public record Goal(@NotNull Exam exam, @NotNull @Min(0) @Max(150) Integer targetScore,
                       @NotNull @Min(1) @Max(200) Integer dailyCount, @NotNull LocalDate examDay) {}
    public record Settings(@NotBlank @Size(max=40) String nickname, @Valid @NotNull Goal goal) {}
    public record Me(String id, String nickname, Role role, Goal goal, int streak, boolean checkedToday) {}
    public record Checkin(LocalDate studyDay, int streak) {}
    public record Token(String accessToken, long expiresIn, Role role) {}
    public record Principal(long userId, Role role, String sessionId) {}
    public record Account(long id, String passwordHash, String nickname, Role role,
                   long authEpoch, LocalDate lastCheckinDay, int streak) {}
    record Issued(Token token, String refresh) {}
}
