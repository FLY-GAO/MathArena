package cn.matharena.shared;

import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.ErrorResponse;

@RestControllerAdvice
class Errors {
    @ExceptionHandler(Api.Failure.class)
    ResponseEntity<?> failure(Api.Failure e) {
        return ResponseEntity.status(e.status).body(Api.error(e.code, e.getMessage()));
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<?> duplicate() {
        return ResponseEntity.status(409).body(Api.error("CONFLICT", "记录已存在，请检查账号或编号"));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> invalid() {
        return ResponseEntity.badRequest().body(Api.error("VALIDATION_FAILED", "请检查输入格式和取值范围"));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> unexpected(Exception e) {
        if (e instanceof ErrorResponse response) {
            return ResponseEntity.status(response.getStatusCode()).body(Api.error("REQUEST_ERROR", "请求无效或接口不存在"));
        }
        Throwable cause = org.springframework.core.NestedExceptionUtils.getMostSpecificCause(e);
        LoggerFactory.getLogger(Errors.class).error("trace={} error={} at={}", Api.trace(),
                cause.getClass().getName(), cause.getStackTrace().length == 0 ? "unknown" : cause.getStackTrace()[0]);
        return ResponseEntity.status(500).body(Api.error("INTERNAL_ERROR", "服务异常，请稍后重试"));
    }
}
