package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.SystemConfig;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/**
 * 在线会话：登录时登记 IP 和设备、设置空闲超时、控制同一账号同时登录的数量；强制下线。
 * <p>
 * 会话本身由 Spring Session 存在 {@code platform.spring_session} 里（多个实例共用），
 * 这里只补充登录信息（{@code session_info}），以及被挤下线、被强制下线的原因（{@code ended_session}），
 * 用户下次操作时告诉他为什么要重新登录。
 */
@Component
class SessionRegistry {

    static final String REPLACED = "REPLACED";
    static final String TERMINATED = "TERMINATED";

    private final JdbcClient jdbc;
    private final SystemConfig config;
    private final LoginLog loginLog;

    SessionRegistry(JdbcClient jdbc, SystemConfig config, LoginLog loginLog) {
        this.jdbc = jdbc;
        this.config = config;
        this.loginLog = loginLog;
    }

    /** 登录成功后调用。 */
    @Transactional
    void registerLogin(SignedInUser user, HttpServletRequest request) {
        ClientType client = ClientType.of(request);
        HttpSession session = request.getSession();
        int idleMinutes = config.integer(client == ClientType.PDA
                ? SecuritySettings.IDLE_TIMEOUT_PDA : SecuritySettings.IDLE_TIMEOUT_PC);
        session.setMaxInactiveInterval(idleMinutes * 60);
        jdbc.sql("""
                        insert into platform.session_info (session_id, user_id, username, ip, client_type, user_agent, login_at)
                        values (:sid, :uid, :username, :ip, :client, :agent, now())
                        on conflict (session_id) do nothing""")
                .param("sid", session.getId()).param("uid", user.id()).param("username", user.getUsername())
                .param("ip", LoginLog.clientIp(request)).param("client", client.name())
                .param("agent", truncate(request.getHeader("User-Agent")))
                .update();
        enforceLimit(user.getUsername(), session.getId());
    }

    /**
     * 同一账号同时登录超过上限时，挤掉最早的会话。当前这次登录的会话还没写进数据库（请求结束时才保存），
     * 所以只要保留"上限 - 1"个已有会话。
     */
    private void enforceLimit(String username, String currentSessionId) {
        int max = config.integer(SecuritySettings.MAX_CONCURRENT_SESSIONS);
        List<String> existing = jdbc.sql("""
                        select session_id from platform.spring_session
                        where principal_name = :username and session_id <> :current and expiry_time > :now
                        order by creation_time desc""")
                .param("username", username).param("current", currentSessionId)
                .param("now", System.currentTimeMillis())
                .query(String.class).list();
        for (String sessionId : existing.subList(Math.min(existing.size(), max - 1), existing.size())) {
            end(sessionId, REPLACED);
            loginLog.record(username, LoginLog.REPLACED, null, Map.of("sessionId", sessionId));
        }
    }

    /** 结束一个会话（被挤下线或被强制下线），并记下原因。 */
    void end(String sessionId, String reason) {
        jdbc.sql("delete from platform.spring_session where session_id = :sid").param("sid", sessionId).update();
        jdbc.sql("delete from platform.session_info where session_id = :sid").param("sid", sessionId).update();
        jdbc.sql("""
                        insert into platform.ended_session (session_id, reason) values (:sid, :reason)
                        on conflict (session_id) do update set reason = excluded.reason, ended_at = now()""")
                .param("sid", sessionId).param("reason", reason).update();
    }

    /** 会话为什么结束了；不是被挤下线或强制下线的返回 null。 */
    String endedReason(String sessionId) {
        return jdbc.sql("select reason from platform.ended_session where session_id = :sid")
                .param("sid", sessionId).query(String.class).optional().orElse(null);
    }

    /** 正常退出登录时调用。 */
    void loggedOut(String sessionId) {
        jdbc.sql("delete from platform.session_info where session_id = :sid").param("sid", sessionId).update();
    }

    /** 当前在线的会话（没有过期的），最近活动的排在前面。 */
    List<OnlineSession> online() {
        return jdbc.sql("""
                        select s.session_id, s.principal_name, u.display_name, i.ip, i.client_type, i.login_at,
                               s.creation_time, s.last_access_time, s.expiry_time
                        from platform.spring_session s
                        left join platform.session_info i on i.session_id = s.session_id
                        left join platform.user_account u on u.username = s.principal_name and not u.deleted
                        where s.principal_name is not null and s.expiry_time > :now
                        order by s.last_access_time desc""")
                .param("now", System.currentTimeMillis())
                .query((rs, n) -> new OnlineSession(rs.getString("session_id"), rs.getString("principal_name"),
                        rs.getString("display_name"), rs.getString("ip"),
                        rs.getString("client_type") == null ? ClientType.PC.name() : rs.getString("client_type"),
                        // 登录时间以登记的为准：会话可能在登录前就已经创建（打开登录页时）
                        rs.getObject("login_at", OffsetDateTime.class) != null
                                ? rs.getObject("login_at", OffsetDateTime.class) : time(rs.getLong("creation_time")),
                        time(rs.getLong("last_access_time")),
                        time(rs.getLong("expiry_time"))))
                .list();
    }

    boolean exists(String sessionId) {
        return jdbc.sql("select count(*) from platform.spring_session where session_id = :sid")
                .param("sid", sessionId).query(Integer.class).single() > 0;
    }

    String usernameOf(String sessionId) {
        return jdbc.sql("select principal_name from platform.spring_session where session_id = :sid")
                .param("sid", sessionId).query(String.class).optional().orElse(null);
    }

    private static OffsetDateTime time(long millis) {
        return OffsetDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneOffset.UTC);
    }

    private static String truncate(String text) {
        return text == null || text.length() <= 300 ? text : text.substring(0, 300);
    }

    /**
     * 一个在线会话。
     *
     * @param sessionId  会话编号（强制下线时用）
     * @param clientType PC 或 PDA
     */
    record OnlineSession(String sessionId, String username, String displayName, String ip, String clientType,
                         OffsetDateTime loginAt, OffsetDateTime lastAccessAt, OffsetDateTime expiresAt) {
    }
}
