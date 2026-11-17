package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.SiteProfile;
import com.wisdytech.mes.platform.SystemConfig;
import com.wisdytech.mes.platform.config.I18nProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 登录、当前用户信息、修改密码、切换语言。退出登录由 Spring Security 处理（POST /api/auth/logout）。
 * <p>
 * 登录时按"登录与安全设置"检查：账号是否被锁定、连续输错锁定、密码是否过期或不符合当前规则，
 * 并登记会话（空闲超时、同时登录数）。
 */
@RestController
@RequestMapping("/api/auth")
class AuthController {

    private static final String ENTITY = "platform.user";
    /** 会话属性：登录时发现的密码问题（WEAK 不符合当前规则、EXPIRED 已过期），修改密码页面据此提示原因 */
    private static final String PASSWORD_NOTICE = "wisdymes.passwordNotice";

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository contextRepository;
    private final SecurityContextHolderStrategy contextHolder = SecurityContextHolder.getContextHolderStrategy();
    private final CsrfAuthenticationStrategy csrfRotation;
    private final AccountService accounts;
    private final UserAccountMapper users;
    private final I18nProperties i18n;
    private final AuditLog audit;
    private final PasswordEncoder passwordEncoder;
    private final SiteProfile site;
    private final PasswordService passwords;
    private final LoginAttempts attempts;
    private final LoginLog loginLog;
    private final SessionRegistry sessions;
    private final SystemConfig config;
    private final JdbcClient jdbc;

    AuthController(AuthenticationManager authenticationManager, SecurityContextRepository contextRepository,
                   AccountService accounts, UserAccountMapper users, I18nProperties i18n, AuditLog audit,
                   PasswordEncoder passwordEncoder, SiteProfile site, PasswordService passwords,
                   LoginAttempts attempts, LoginLog loginLog, SessionRegistry sessions, SystemConfig config,
                   JdbcClient jdbc) {
        this.authenticationManager = authenticationManager;
        this.contextRepository = contextRepository;
        CsrfTokenRepository csrfTokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        this.csrfRotation = new CsrfAuthenticationStrategy(csrfTokens);
        this.accounts = accounts;
        this.users = users;
        this.i18n = i18n;
        this.audit = audit;
        this.passwordEncoder = passwordEncoder;
        this.site = site;
        this.passwords = passwords;
        this.attempts = attempts;
        this.loginLog = loginLog;
        this.sessions = sessions;
        this.config = config;
        this.jdbc = jdbc;
    }

    record LoginRequest(@NotBlank String username, @NotBlank String password) {
    }

    /**
     * @param mustChangePassword    为真时前端只允许进入修改密码页面，其他接口也会被拒绝
     * @param locale                界面语言，例如 zh-CN；前端用它切换界面，并在每个请求的 Accept-Language 里带上
     * @param permissions           权限编码，前端据此显示菜单和按钮
     * @param passwordNotice        修改密码页面要说明的原因：EXPIRED 已过期、WEAK 不符合当前规则；没有时为 null
     * @param passwordExpiresInDays 密码还有几天过期（快到期时才有，用来提醒），否则为 null
     */
    record Me(String username, String displayName, String locale, boolean mustChangePassword,
              List<String> permissions, String passwordNotice, Integer passwordExpiresInDays) {
    }

    record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword) {
    }

    record LocaleRequest(@NotBlank String locale) {
    }

    @PostMapping("/login")
    Me login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        String username = AccountService.normalize(body.username());
        UserAccount account = accounts.findByUsername(username);
        if (account != null) {
            long locked = attempts.lockedMinutes(account);
            if (locked > 0) {
                loginLog.record(username, LoginLog.LOGIN_FAILED, request, Map.of("reason", "locked"));
                throw new BusinessException(HttpStatus.UNAUTHORIZED, "platform.auth.locked", locked);
            }
        }
        Authentication result;
        try {
            result = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(username, body.password()));
        } catch (DisabledException e) {
            loginLog.record(username, LoginLog.LOGIN_FAILED, request, Map.of("reason", "disabled"));
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "platform.auth.disabled");
        } catch (AuthenticationException e) {
            loginLog.record(username, LoginLog.LOGIN_FAILED, request, Map.of("reason", "badCredentials"));
            long lockedNow = account == null ? 0 : attempts.failed(account, request);
            if (lockedNow > 0) {
                throw new BusinessException(HttpStatus.UNAUTHORIZED, "platform.auth.locked", lockedNow);
            }
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "platform.auth.badCredentials");
        }
        SignedInUser user = (SignedInUser) result.getPrincipal();
        attempts.succeeded(user.id());

        // 密码过期，或者不符合当前的规则（规则改严了以后），按设置强制修改或只提醒
        UserAccount signedIn = accounts.findById(user.id());
        String notice = null;
        boolean forceChange = false;
        if (passwords.expired(signedIn.getPasswordChangedAt())) {
            notice = "EXPIRED";
            forceChange = true;
        } else if (!passwords.meetsRules(body.password())) {
            notice = "WEAK";
            forceChange = SecuritySettings.ENFORCE.equals(config.text(SecuritySettings.PASSWORD_ENFORCEMENT));
        }
        if (forceChange) {
            jdbc.sql("update platform.user_account set must_change_password = true where id = :id")
                    .param("id", user.id()).update();
            user = accounts.reload(user.id());
            result = UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
        }

        // 登录成功后换一个会话编号和防伪令牌，防止登录前被人塞进来的编号继续有效
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        SecurityContext context = contextHolder.createEmptyContext();
        context.setAuthentication(result);
        contextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
        csrfRotation.onAuthentication(result, request, response);
        // 立即生成新的防伪令牌并写回 Cookie，否则登录后紧接着的修改请求会因为没有令牌被拒绝
        ((CsrfToken) request.getAttribute(CsrfToken.class.getName())).getToken();

        HttpSession session = request.getSession();
        if (notice != null) {
            session.setAttribute(PASSWORD_NOTICE, notice);
        }
        sessions.registerLogin(user, request);
        loginLog.record(username, LoginLog.LOGIN, request, null);
        return me(user, request);
    }

    @GetMapping("/me")
    Me me(@AuthenticationPrincipal SignedInUser user, HttpServletRequest request) {
        UserAccount account = accounts.findById(user.id());
        // 用户没有自己选语言时，用工厂信息里的默认语言
        String locale = account.getLocale() != null ? account.getLocale() : site.current().defaultLocale().toLanguageTag();
        HttpSession session = request.getSession(false);
        String notice = session == null ? null : (String) session.getAttribute(PASSWORD_NOTICE);
        return new Me(account.getUsername(), account.getDisplayName(), locale,
                Boolean.TRUE.equals(account.getMustChangePassword()), user.permissions().stream().sorted().toList(),
                notice, passwords.daysUntilExpiry(account.getPasswordChangedAt()));
    }

    /** 当前的密码规则（"登录与安全设置"里配置），修改密码页面显示给用户看。 */
    record PasswordRules(int minLength, int maxLength, int minCharClasses) {
    }

    @GetMapping("/password-rules")
    PasswordRules passwordRules() {
        return new PasswordRules(config.integer(SecuritySettings.PASSWORD_MIN_LENGTH), PasswordService.MAX_LENGTH,
                config.integer(SecuritySettings.PASSWORD_MIN_CHAR_CLASSES));
    }

    @PutMapping("/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody ChangePasswordRequest body,
                        HttpServletRequest request, HttpServletResponse response) {
        UserAccount account = accounts.findById(user.id());
        if (!passwordEncoder.matches(body.currentPassword(), account.getPasswordHash())) {
            throw new BusinessException("platform.auth.currentPasswordWrong");
        }
        passwords.change(user.id(), body.currentPassword(), body.newPassword());
        // 会话里的身份同步更新，否则本次登录期间仍会被要求改密码
        Authentication current = contextHolder.getContext().getAuthentication();
        SignedInUser updated = user.passwordChanged();
        SecurityContext context = contextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(updated, null,
                current.getAuthorities()));
        contextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(PASSWORD_NOTICE);
        }
        audit.record(ENTITY, user.id(), AuditLog.CHANGE_PASSWORD, account.getUsername(), null);
    }

    @PutMapping("/me/locale")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeLocale(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody LocaleRequest body) {
        Locale locale = Locale.forLanguageTag(body.locale());
        if (!i18n.isSupported(locale)) {
            throw new BusinessException("platform.i18n.unsupported", body.locale());
        }
        UserAccount account = accounts.findById(user.id());
        account.setLocale(locale.toLanguageTag());
        if (users.updateById(account) == 0) {
            throw BusinessException.staleVersion();
        }
    }
}
