package com.wisdytech.mes.production.support;

import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * 防重复提交（2026-11-26）：上料、下料、收料这类会记账的请求带请求头 {@code Idempotency-Key}（客户端生成的唯一请求号，
 * 网络断了重试时用同一个）。同一个请求号只处理一次，重试时直接返回第一次的结果，不会重复入账。
 * <p>
 * 做法：在业务的同一个事务里先插入请求号（主键），插不进去说明处理过了：读出保存的结果返回；
 * 两个相同的请求同时到达时，后一个会等前一个提交后再读结果。没带请求头的请求照常处理（不防重）。
 */
@Component
public class Idempotency {

    public static final String HEADER = "Idempotency-Key";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    Idempotency(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * @param key      请求号，为空时不防重
     * @param endpoint 哪个操作（同一个请求号不能用在两个操作上）
     */
    @Transactional
    public <T> T run(String key, String endpoint, Class<T> type, Supplier<T> work) {
        if (!StringUtils.hasText(key)) {
            return work.get();
        }
        String k = key.strip();
        if (k.length() > 100) {
            throw new BusinessException("production.idempotency.keyTooLong");
        }
        int inserted = jdbc.sql("""
                        insert into production.request_log (idempotency_key, endpoint, created_by, created_at)
                        values (:k, :e, :u, now()) on conflict (idempotency_key) do nothing""")
                .param("k", k).param("e", endpoint).param("u", CurrentUser.username()).update();
        if (inserted == 0) {
            record Saved(String endpoint, String response) {
            }
            Optional<Saved> saved = jdbc.sql("""
                            select endpoint, response from production.request_log where idempotency_key = :k""")
                    .param("k", k).query((rs, i) -> new Saved(rs.getString(1), rs.getString(2))).optional();
            if (saved.isEmpty() || !endpoint.equals(saved.get().endpoint()) || saved.get().response() == null) {
                throw new BusinessException(HttpStatus.CONFLICT, "production.idempotency.reused", k);
            }
            return json.readValue(saved.get().response(), type);
        }
        T result = work.get();
        jdbc.sql("update production.request_log set response = :r where idempotency_key = :k")
                .param("r", json.writeValueAsString(result)).param("k", k).update();
        return result;
    }
}
