package cn.matharena.shared;

import java.util.UUID;
import org.slf4j.MDC;

public record Api<T>(String code, String message, String traceId, T data) {
    public static String trace() {
        String id = MDC.get("traceId");
        return id == null ? UUID.randomUUID().toString() : id;
    }

    public static <T> Api<T> ok(T data) {
        return new Api<>("OK", "成功", trace(), data);
    }

    public static Api<Void> error(String code, String message) {
        return new Api<>(code, message, trace(), null);
    }

    public static class Failure extends RuntimeException {
        public final int status;
        public final String code;
        public Failure(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }
}
