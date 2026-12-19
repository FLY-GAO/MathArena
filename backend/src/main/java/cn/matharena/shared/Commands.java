package cn.matharena.shared;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class Commands {
    private final JdbcTemplate db;
    private final ObjectMapper mapper;
    private final TransactionTemplate tx;

    public Commands(JdbcTemplate db, ObjectMapper mapper, TransactionTemplate tx) {
        this.db = db;
        this.mapper = mapper;
        this.tx = tx;
    }

    public String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    public <T> T read(String value, Class<T> type) {
        try { return mapper.readValue(value, type); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    // 串行化同一用户的短写操作。回执和业务变更同时提交，重试先重放再检查场次状态。
    public Api<?> run(long user, String key, String path, Object body, Supplier<?> operation) {
        return runGuarded(user,key,path,body,()->{},operation);
    }

    public Api<?> runGuarded(long user,String key,String path,Object body,Runnable guard,Supplier<?> operation) {
        if (!key.matches("[A-Za-z0-9_-]{16,64}")) throw new Api.Failure(400,"INVALID_KEY","请求标识不符合要求");
        byte[] hash;
        try {
            hash = MessageDigest.getInstance("SHA-256").digest((path+"\n"+json(body)).getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        return tx.execute(status -> {
            db.queryForObject("SELECT id FROM account WHERE id=? FOR UPDATE", Long.class, user);
            guard.run();
            var saved = db.query("SELECT body_hash,response_json FROM command_receipt WHERE actor_id=? AND request_key=?",
                    (rs,i) -> {
                        if (!MessageDigest.isEqual(hash,rs.getBytes(1))) throw new Api.Failure(409,"KEY_REUSED","请求标识已用于其他操作");
                        return read(rs.getString(2), JsonNode.class);
                    },user,key);
            if (!saved.isEmpty()) return Api.ok(saved.get(0));
            Object data = operation.get();
            db.update("INSERT INTO command_receipt(actor_id,request_key,body_hash,response_json) VALUES(?,?,?,?)",
                    user,key,hash,json(data));
            return Api.ok(data);
        });
    }
}
