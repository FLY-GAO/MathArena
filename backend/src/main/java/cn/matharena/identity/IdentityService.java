package cn.matharena.identity;

import cn.matharena.identity.Identity.*;
import cn.matharena.shared.Api;
import cn.matharena.shared.Api.Failure;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class IdentityService {
    private final IdentityMapper db;
    private final PasswordEncoder encoder;
    private final Tokens jwt;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final org.springframework.context.ApplicationEventPublisher events;
    public record Logout(String sessionId) {}

    IdentityService(IdentityMapper db, PasswordEncoder encoder, Tokens jwt, Clock clock, TransactionTemplate tx,
                    org.springframework.context.ApplicationEventPublisher events) {
        this.events=events;
        this.db = db;
        this.encoder = encoder;
        this.jwt = jwt;
        this.clock = clock;
        this.tx = tx;
    }

    void register(Registration form, Role role) {
        String login = form.login().toLowerCase(Locale.ROOT);
        if (tooLong(form.password())) throw new Failure(400, "PASSWORD_LENGTH", "密码不能超过 72 个 UTF-8 字节");
        String hash = encoder.encode(form.password());
        tx.executeWithoutResult(status -> {
            db.create(login, hash, form.nickname().strip(), role);
            long id = db.byLogin(login).id();
            if (role == Role.STUDENT) {
                db.saveGoal(id, new Goal(Exam.MATH_1, 120, 20, LocalDate.now(clock).plusMonths(6)));
            } else {
                db.audit(id, "BOOTSTRAP_ADMIN", Api.trace());
            }
        });
    }

    private boolean tooLong(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > 72;
    }

    Issued login(Credentials form) {
        Account a = db.byLogin(form.login().toLowerCase(Locale.ROOT));
        if (a == null || tooLong(form.password()) || !encoder.matches(form.password(), a.passwordHash())) {
            throw new Failure(401, "BAD_CREDENTIALS", "账号或密码错误");
        }
        String sid = UUID.randomUUID().toString();
        Instant expires = clock.instant().plusSeconds(Tokens.REFRESH_SECONDS);
        Issued pair = issue(a.id(), sid, a.role(), expires);
        db.session(sid, a.id(), digest(pair.refresh()), LocalDateTime.ofInstant(expires, ZoneOffset.UTC), a.authEpoch());
        return pair;
    }

    private Issued issue(long user, String sid, Role role, Instant expires) {
        String access = jwt.sign(user, sid, "access", clock.instant().plusSeconds(jwt.accessSeconds));
        return new Issued(new Token(access, jwt.accessSeconds, role), jwt.sign(user, sid, "refresh", expires));
    }

    private byte[] digest(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    Principal authenticate(String access) {
        Tokens.Session s = jwt.read(access, "access");
        return new Principal(s.user(), requireActive(s), s.id());
    }

    private Role requireActive(Tokens.Session s) {
        Role role = db.active(s.id(), s.user());
        if (role == null) throw Tokens.revoked();
        return role;
    }

    @Transactional
    public Issued refresh(String value) {
        Tokens.Session s = jwt.read(value, "refresh");
        Instant expires = clock.instant().plusSeconds(Tokens.REFRESH_SECONDS);
        Issued next = issue(s.user(), s.id(), requireActive(s), expires);
        // 条件更新是轮换的唯一提交点。并发请求中只有一个能替换旧摘要。
        if (db.rotate(s.id(), s.user(), digest(value), digest(next.refresh()),
                LocalDateTime.ofInstant(expires, ZoneOffset.UTC)) != 1) throw Tokens.revoked();
        return next;
    }

    void logout(String value) {
        if (value == null) return;
        try {
            Tokens.Session s = jwt.read(value, "refresh");
            db.revoke(s.id(), s.user());
            events.publishEvent(new Logout(s.id()));
        } catch (Failure ignored) {
            // 失效 Cookie 仍可由客户端清除。
        }
    }

    Me me(long user) {
        Account a = db.byId(user);
        if (a == null) throw Tokens.revoked();
        LocalDate today = LocalDate.now(clock);
        boolean checked = today.equals(a.lastCheckinDay());
        int streak = checked || today.minusDays(1).equals(a.lastCheckinDay()) ? a.streak() : 0;
        return new Me(Long.toString(user), a.nickname(), a.role(), db.goal(user), streak, checked);
    }

    @Transactional
    public Me save(long user, String name, Goal goal) {
        if (name != null) db.nickname(user, name.strip());
        if (goal != null) db.saveGoal(user, goal);
        return me(user);
    }

    @Transactional
    public Checkin checkin(long user) {
        Account a = db.lock(user);
        if (a == null) throw Tokens.revoked();
        LocalDate today = LocalDate.now(clock);
        if (today.equals(a.lastCheckinDay())) return new Checkin(today, a.streak());
        int streak = nextStreak(a.lastCheckinDay(), a.streak(), today);
        db.checkin(user, today, streak);
        db.streak(user, today, streak);
        db.invalidateBoard();
        return new Checkin(today, streak);
    }

    static int nextStreak(LocalDate last, int streak, LocalDate today) {
        return today.minusDays(1).equals(last) ? streak + 1 : 1;
    }

    List<Checkin> calendar(long user, LocalDate from, LocalDate to) {
        if (to.isBefore(from) || to.isAfter(from.plusDays(365))) {
            throw new Failure(400, "INVALID_RANGE", "日期范围应在 1 到 366 天内");
        }
        return db.calendar(user, from, to);
    }

    @Transactional
    public long students(long actor) {
        db.audit(actor, "VIEW_STUDENT_COUNT", Api.trace());
        return db.students();
    }
}
