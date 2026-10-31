package com.wisdytech.mes.platform.audit;

import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 审计日志写入 {@code platform.audit_log}。只新增，不修改，不删除。
 */
@Component
class JdbcAuditLog implements AuditLog {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    JdbcAuditLog(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void record(String entityType, Object entityId, String action, String summary, Object detail) {
        jdbc.sql("""
                        insert into platform.audit_log (username, action, entity_type, entity_id, summary, detail)
                        values (:username, :action, :entityType, :entityId, :summary, cast(:detail as jsonb))
                        """)
                .param("username", CurrentUser.username())
                .param("action", action)
                .param("entityType", entityType)
                .param("entityId", entityId == null ? null : entityId.toString())
                .param("summary", summary)
                .param("detail", detail == null ? null : json.writeValueAsString(detail))
                .update();
    }
}
