package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.config.I18nProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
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

/**
 * 登录、当前用户信息、切换语言。退出登录由 Spring Security 处理（POST /api/auth/logout）。
 */
@RestController
@RequestMapping("/api/auth")
class AuthController {

    private static final String ENTITY = "platform.user";

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository contextRepository;
    private final SecurityContextHolderStrategy contextHolder = SecurityContextHolder.getContextHolderStrategy();
    private final CsrfAuthenticationStrategy csrfRotation;
    private final AccountService accounts;
    private final UserAccountMapper users;
    private final I18nProperties i18n;
    private final AuditLog audit;

    AuthController(AuthenticationManager authenticationManager, SecurityContextRepository contextRepository,
                   AccountService accounts, UserAccountMapper users, I18nProperties i18n, AuditLog audit) {
        this.authenticationManager = authenticationManager;
        this.contextRepository = contextRepository;
        CsrfTokenRepository csrfTokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        this.csrfRotation = new CsrfAuthenticationStrategy(csrfTokens);
        this.accounts = accounts;
        this.users = users;
        this.i18n = i18n;
        this.audit = audit;
    }

    record LoginRequest(@NotBlank String username, @NotBlank String password) {
    }

    /**
     * @param locale      界面语言，例如 zh-CN；前端用它切换界面，并在每个请求的 Accept-Language 里带上
     * @param permissions 权限编码，前端据此显示菜单和按钮
     */
    record Me(String username, String displayName, String locale, List<String> permissions) {
    }

    record LocaleRequest(@NotBlank String locale) {
    }

    @PostMapping("/login")
    Me login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        String username = AccountService.normalize(body.username());
        Authentication result;
        try {
            result = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(username, body.password()));
        } catch (DisabledException e) {
            audit.record(ENTITY, null, AuditLog.LOGIN_FAILED, username, null);
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "platform.auth.disabled");
        } catch (AuthenticationException e) {
            audit.record(ENTITY, null, AuditLog.LOGIN_FAILED, username, null);
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "platform.auth.badCredentials");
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

        SignedInUser user = (SignedInUser) result.getPrincipal();
        audit.record(ENTITY, user.id(), AuditLog.LOGIN, username, null);
        return me(user);
    }

    @GetMapping("/me")
    Me me(@AuthenticationPrincipal SignedInUser user) {
        UserAccount account = accounts.findById(user.id());
        String locale = account.getLocale() != null ? account.getLocale() : i18n.defaultLocale().toLanguageTag();
        return new Me(account.getUsername(), account.getDisplayName(), locale,
                user.permissions().stream().sorted().toList());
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
