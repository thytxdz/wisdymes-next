package com.wisdytech.mes.platform.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 每个请求开始时，按数据库里的最新情况刷新当前用户的权限（2026-11-16 决策：改了权限立即生效）。
 * <ul>
 *   <li>管理员改了角色的权限、给用户换了角色、停用了角色：用户的下一个请求就按新权限检查，不用重新登录；</li>
 *   <li>用户被停用或删除：会话立即作废，下一个请求返回 401；</li>
 *   <li>管理员重置了密码：下一个请求就要求先改密码。</li>
 * </ul>
 * 会话里保存的身份不改（只替换本次请求的），所以多个实例之间不需要互相通知。
 * 代价是每个请求多两次很小的查询（按主键查用户、查权限），对 MES 的请求量可以接受。
 */
class PermissionRefreshFilter extends OncePerRequestFilter {

    private final AccountService accounts;
    private final SecurityContextHolderStrategy contextHolder = SecurityContextHolder.getContextHolderStrategy();

    PermissionRefreshFilter(AccountService accounts) {
        this.accounts = accounts;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = contextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof SignedInUser user) {
            SignedInUser fresh = accounts.reload(user.id());
            if (fresh == null) {
                contextHolder.clearContext();
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
            } else {
                SecurityContext context = contextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(fresh, null,
                        fresh.getAuthorities()));
                contextHolder.setContext(context);
            }
        }
        chain.doFilter(request, response);
    }
}
