package com.wisdytech.mes.execution.eip;

import com.wisdytech.mes.execution.engine.EventModels.EventOutcome;
import com.wisdytech.mes.execution.engine.EventModels.UnitOutcome;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalContext;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalEventRequest;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalEventResult;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalPass;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalSignOn;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalStationOption;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalUnitResult;
import com.wisdytech.mes.execution.engine.TerminalModels.TerminalWip;
import com.wisdytech.mes.execution.engine.TerminalService;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

/**
 * 工位终端的接口（2026-11-25）。只在 eip 进程里注册：执行数据只由 eip 写（第 5.2 节）。
 * 浏览器经 nginx（开发时经 Vite）把 {@code /eip/} 转给 eip，用 mes-server 登录得到的会话（会话存在数据库里）。
 * <p>
 * 这些接口出现在管理端的接口文档里（测试时 mes-server 也打开 EIP），前端才有类型；生产环境的 mes-server 不提供它们。
 */
@RestController
@RequestMapping("/eip/v1/terminal")
@ConditionalOnProperty(name = "wisdymes.eip.enabled", havingValue = "true")
@PreAuthorize("hasAuthority('execution.terminal.use')")
class TerminalController {

    private final TerminalService terminal;
    private final MessageSource messages;

    TerminalController(TerminalService terminal, MessageSource messages) {
        this.terminal = terminal;
        this.messages = messages;
    }

    /** 选工位：有启用设备、设置了工序的工位，按编码、产线、工序搜索，最多 50 个 */
    @GetMapping("/stations")
    List<TerminalStationOption> stations(@RequestParam(required = false) String keyword) {
        return terminal.stations(keyword);
    }

    @GetMapping("/stations/{code}")
    TerminalContext context(@PathVariable String code) {
        return terminal.context(code);
    }

    /** 人员刷工牌（或输入工号）登录工位 */
    @PostMapping("/stations/{code}/sign-on")
    TerminalContext signOn(@PathVariable String code, @Valid @RequestBody TerminalSignOn body) {
        return terminal.signOn(code, body.badge());
    }

    @PostMapping("/stations/{code}/sign-off")
    TerminalContext signOff(@PathVariable String code) {
        return terminal.signOff(code);
    }

    /** 进站、出站、一步过站：按设备事件处理（来源 TERMINAL），返回和设备一样的结果 */
    @PostMapping("/stations/{code}/events")
    TerminalEventResult event(@PathVariable String code, @Valid @RequestBody TerminalEventRequest body) {
        return render(terminal.submit(code, body), LocaleContextHolder.getLocale());
    }

    /** 在这个工位进站了还没出站的在制品 */
    @GetMapping("/stations/{code}/wip")
    List<TerminalWip> wip(@PathVariable String code) {
        return terminal.wip(code);
    }

    /** 这个工位最近的过站记录 */
    @GetMapping("/stations/{code}/passes")
    List<TerminalPass> passes(@PathVariable String code, @RequestParam(defaultValue = "50") int limit) {
        return terminal.passes(code, limit);
    }

    private TerminalEventResult render(EventOutcome o, Locale locale) {
        long rejected = o.units().stream().filter(u -> !u.ok()).count();
        String status = o.errorCode() != null || (rejected > 0 && rejected == o.units().size()) ? "REJECTED"
                : rejected > 0 ? "PARTIAL" : "OK";
        List<TerminalUnitResult> units = o.units().stream().map(u -> unit(u, locale)).toList();
        return new TerminalEventResult(o.eventId().toString(), o.duplicate(), status, o.errorCode(),
                o.errorCode() == null ? null : text(o.errorCode(), o.errorArgs(), locale), units);
    }

    private TerminalUnitResult unit(UnitOutcome u, Locale locale) {
        return u.ok() ? new TerminalUnitResult(u.code(), "OK", u.state(), u.operation(), null, null)
                : new TerminalUnitResult(u.code(), "REJECTED", null, null, u.errorCode(),
                text(u.errorCode(), u.args(), locale));
    }

    private String text(String code, List<String> args, Locale locale) {
        return messages.getMessage(code, args.toArray(), code, locale);
    }
}
