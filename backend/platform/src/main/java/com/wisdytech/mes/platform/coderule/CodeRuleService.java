package com.wisdytech.mes.platform.coderule;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CodeFormat;
import com.wisdytech.mes.platform.CodeFormat.Segment;
import com.wisdytech.mes.platform.CodeGenerator;
import com.wisdytech.mes.platform.CodeRule;
import com.wisdytech.mes.platform.SiteProfile;
import com.wisdytech.mes.platform.coderule.CodeRuleDtos.CodeRuleView;
import com.wisdytech.mes.platform.coderule.CodeRuleDtos.PreviewResult;
import com.wisdytech.mes.platform.security.PermissionCatalog;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 编码规则：按格式拼编码、取流水号。
 * <ul>
 *   <li>日期按<b>工厂时区</b>和规则的<b>换日时间</b>算"生产日"（夜班跨零点仍算前一天），不用服务器时区；</li>
 *   <li>流水号按"规则 + 归零周期"在数据库里原子递增（{@code insert ... on conflict do update ... returning}），
 *   多个实例同时取号也不会重号；改了格式（例如改了前缀）流水号不会重新开始，避免和改之前的编号重复；</li>
 *   <li>流水号超过位数直接报错，不会悄悄变长（打印模板和设备扫码都按固定长度）。</li>
 * </ul>
 */
@Service
class CodeRuleService implements CodeGenerator {

    static final String ENTITY = "platform.codeRule";
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };
    /** 预览时把"下一个之后的几个"也算出来，方便看出流水号怎么递增 */
    private static final int PREVIEW_COUNT = 3;

    private final Map<String, CodeRule> rules = new LinkedHashMap<>();
    private final CodeRuleFormatMapper mapper;
    private final JdbcClient jdbc;
    private final SiteProfile site;
    private final AuditLog audit;
    private final JsonMapper json;
    private final MessageSource messages;

    CodeRuleService(List<CodeRule> declared, CodeRuleFormatMapper mapper, JdbcClient jdbc, SiteProfile site,
                    AuditLog audit, JsonMapper json, MessageSource messages) {
        declared.stream().sorted(Comparator.comparing(CodeRule::code)).forEach(r -> {
            if (rules.put(r.code(), r) != null) {
                throw new IllegalStateException("编码规则重复声明：" + r.code());
            }
        });
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.site = site;
        this.audit = audit;
        this.json = json;
        this.messages = messages;
    }

    /**
     * 取下一个编号。在独立的小事务里完成并立即提交，不会因为调用方的业务事务很长而让其他人排队等号。
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String next(String ruleCode) {
        CodeRule rule = rules.get(ruleCode);
        if (rule == null) {
            throw new IllegalArgumentException("没有声明这个编码规则：" + ruleCode);
        }
        CodeFormat format = currentFormat(ruleCode, rule);
        LocalDate day = productionDay(format);
        Segment serial = format.serial();
        String scope = scopeKey(serial.reset(), day);
        long value = jdbc.sql("""
                        insert into platform.code_sequence (rule_code, scope_key, value) values (:rule, :scope, :start)
                        on conflict (rule_code, scope_key)
                        do update set value = code_sequence.value + 1, updated_at = now()
                        returning value""")
                .param("rule", ruleCode).param("scope", scope).param("start", serial.start())
                .query(Long.class).single();
        if (value >= Math.pow(10, serial.length())) {
            throw BusinessException.conflict("platform.codeRule.exhausted", ruleCode, serial.length());
        }
        return render(format, day, value);
    }

    // ---------- 页面 ----------

    @Transactional(readOnly = true)
    List<CodeRuleView> list() {
        Set<String> granted = PermissionCatalog.currentUserPermissions();
        return rules.values().stream().filter(r -> granted.contains(r.readPermission()))
                .map(r -> view(r, granted)).toList();
    }

    @Transactional(readOnly = true)
    CodeRuleView get(String code) {
        CodeRule rule = readable(code);
        return view(rule, PermissionCatalog.currentUserPermissions());
    }

    @Transactional
    CodeRuleView save(String code, CodeFormat format, Integer version) {
        CodeRule rule = editable(code);
        format.validate();
        CodeRuleFormat current = saved(code);
        if (!Objects.equals(current == null ? null : current.getVersion(), version)) {
            throw BusinessException.staleVersion();
        }
        CodeFormat before = current == null ? rule.defaultFormat() : parse(current);
        Map<String, Object> stored = json.convertValue(format, MAP);
        if (current == null) {
            CodeRuleFormat created = new CodeRuleFormat();
            created.setRuleCode(code);
            created.setCondition(Map.of());
            created.setPriority(0);
            created.setFormat(stored);
            try {
                mapper.insert(created);
            } catch (DuplicateKeyException e) {
                throw BusinessException.staleVersion();
            }
        } else {
            current.setFormat(stored);
            if (mapper.updateById(current) == 0) {
                throw BusinessException.staleVersion();
            }
        }
        audit.record(ENTITY, code, AuditLog.UPDATE, code, Map.of("before", before, "after", format));
        return get(code);
    }

    @Transactional
    CodeRuleView reset(String code) {
        CodeRule rule = editable(code);
        CodeRuleFormat current = saved(code);
        if (current != null) {
            mapper.deleteById(current);
            audit.record(ENTITY, code, AuditLog.UPDATE, code,
                    Map.of("before", parse(current), "after", rule.defaultFormat(), "reset", true));
        }
        return get(code);
    }

    /** 预览：按给定的格式，接下来几个编号会是什么（不占号）。编辑格式时实时预览用。 */
    @Transactional(readOnly = true)
    PreviewResult preview(String code, CodeFormat format) {
        readable(code);
        format.validate();
        List<String> next = peek(code, format, PREVIEW_COUNT);
        return new PreviewResult(next.getFirst(), next.subList(1, next.size()));
    }

    // ---------- 内部 ----------

    private CodeRuleView view(CodeRule rule, Set<String> granted) {
        Locale locale = LocaleContextHolder.getLocale();
        CodeRuleFormat saved = saved(rule.code());
        CodeFormat format = saved == null ? rule.defaultFormat() : parse(saved);
        String preview;
        try {
            preview = peek(rule.code(), format, 1).getFirst();
        } catch (BusinessException e) {
            preview = text(e.getCode(), locale, e.getArgs());
        }
        return new CodeRuleView(rule.code(), text("codeRule.name." + rule.code(), locale),
                text("codeRule.hint." + rule.code(), locale), rule.module(),
                text("permission.module." + rule.module(), locale), granted.contains(rule.editPermission()),
                rule.defaultFormat(), format, saved != null, saved == null ? null : saved.getVersion(), preview,
                saved == null ? null : saved.getUpdatedBy(), saved == null ? null : saved.getUpdatedAt());
    }

    /** 不占号地算出接下来的几个编号。 */
    private List<String> peek(String ruleCode, CodeFormat format, int count) {
        LocalDate day = productionDay(format);
        Segment serial = format.serial();
        Long current = jdbc.sql("select value from platform.code_sequence where rule_code = :rule and scope_key = :scope")
                .param("rule", ruleCode).param("scope", scopeKey(serial.reset(), day))
                .query(Long.class).optional().orElse(null);
        long first = current == null ? serial.start() : current + 1;
        List<String> result = new ArrayList<>();
        for (long v = first; v < first + count; v++) {
            if (v >= Math.pow(10, serial.length())) {
                if (result.isEmpty()) {
                    throw BusinessException.conflict("platform.codeRule.exhausted", ruleCode, serial.length());
                }
                break;
            }
            result.add(render(format, day, v));
        }
        return result;
    }

    private static String render(CodeFormat format, LocalDate day, long serial) {
        StringBuilder code = new StringBuilder();
        List<Segment> segments = format.segments();
        for (int i = 0; i < segments.size(); i++) {
            Segment s = segments.get(i);
            switch (s.type()) {
                case TEXT -> code.append(s.text());
                case DATE -> code.append(day.format(DateTimeFormatter.ofPattern(s.pattern())));
                case SERIAL -> code.append(String.format("%0" + s.length() + "d", serial));
            }
            if (i < segments.size() - 1 && s.separator() != null) {
                code.append(s.separator());
            }
        }
        return code.toString();
    }

    /** 生产日：工厂当地时间早于换日时间的，算前一天。 */
    private LocalDate productionDay(CodeFormat format) {
        ZonedDateTime now = ZonedDateTime.now(site.current().timeZone());
        LocalTime start = format.dayStart() == null || format.dayStart().isBlank()
                ? LocalTime.MIDNIGHT : LocalTime.parse(format.dayStart());
        return now.toLocalTime().isBefore(start) ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    }

    private static String scopeKey(CodeFormat.Reset reset, LocalDate day) {
        return switch (reset) {
            case NEVER -> "-";
            case DAILY -> day.format(DateTimeFormatter.BASIC_ISO_DATE);
            case MONTHLY -> day.format(DateTimeFormatter.ofPattern("yyyyMM"));
            case YEARLY -> String.valueOf(day.getYear());
        };
    }

    private CodeFormat currentFormat(String code, CodeRule rule) {
        CodeRuleFormat saved = saved(code);
        return saved == null ? rule.defaultFormat() : parse(saved);
    }

    private CodeRuleFormat saved(String code) {
        // 第一版只有默认格式（条件为空）；以后加条件规则时在这里按条件和优先级挑选
        return mapper.selectList(Wrappers.<CodeRuleFormat>lambdaQuery().eq(CodeRuleFormat::getRuleCode, code))
                .stream().filter(f -> f.getCondition() == null || f.getCondition().isEmpty()).findFirst().orElse(null);
    }

    private CodeFormat parse(CodeRuleFormat saved) {
        return json.convertValue(saved.getFormat(), CodeFormat.class);
    }

    private CodeRule readable(String code) {
        CodeRule rule = rules.get(code);
        if (rule == null) {
            throw BusinessException.notFound("platform.codeRule.notFound", code);
        }
        if (!PermissionCatalog.currentUserPermissions().contains(rule.readPermission())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "platform.auth.forbidden");
        }
        return rule;
    }

    private CodeRule editable(String code) {
        CodeRule rule = readable(code);
        if (!PermissionCatalog.currentUserPermissions().contains(rule.editPermission())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "platform.auth.forbidden");
        }
        return rule;
    }

    private String text(String key, Locale locale, Object... args) {
        return messages.getMessage(key, args, key, locale);
    }
}
