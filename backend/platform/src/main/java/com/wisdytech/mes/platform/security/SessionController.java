package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.PermissionGroup;
import com.wisdytech.mes.platform.security.SessionRegistry.OnlineSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 在线用户：实时列出没有过期的会话（来自数据库里的会话表，多个实例也准确），管理员可以强制下线。
 */
@RestController
@RequestMapping("/api/platform/sessions")
class SessionController {

    static final String GROUP = "platform.session";
    static final String READ = GROUP + ".read";
    /** 强制下线是特殊动作 */
    static final String TERMINATE = GROUP + ".terminate";

    private final SessionRegistry sessions;
    private final LoginLog loginLog;
    private final AuditLog audit;

    SessionController(SessionRegistry sessions, LoginLog loginLog, AuditLog audit) {
        this.sessions = sessions;
        this.loginLog = loginLog;
        this.audit = audit;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<OnlineSession> list() {
        return sessions.online();
    }

    /** 强制下线。被踢的用户下一次操作时回到登录页，并看到"已被管理员强制下线"。不能踢自己。 */
    @DeleteMapping("/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + TERMINATE + "')")
    @Transactional
    void terminate(@PathVariable String sessionId, HttpServletRequest request) {
        HttpSession mine = request.getSession(false);
        if (mine != null && mine.getId().equals(sessionId)) {
            throw new BusinessException("platform.session.cannotTerminateSelf");
        }
        String username = sessions.usernameOf(sessionId);
        if (username == null) {
            throw BusinessException.notFound("platform.session.notFound");
        }
        sessions.end(sessionId, SessionRegistry.TERMINATED);
        loginLog.record(username, LoginLog.TERMINATED, null, Map.of("by", request.getRemoteUser() == null
                ? "" : request.getRemoteUser()));
        audit.record("platform.session", sessionId, "TERMINATE", username, null);
    }

    @Configuration(proxyBeanMethods = false)
    static class Permissions {
        @Bean
        PermissionGroup sessionPermissionGroup() {
            return new PermissionGroup(GROUP, List.of(PermissionGroup.READ, "terminate"));
        }
    }
}
