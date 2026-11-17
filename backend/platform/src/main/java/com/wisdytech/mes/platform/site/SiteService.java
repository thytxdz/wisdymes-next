package com.wisdytech.mes.platform.site;

import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.SiteInfo;
import com.wisdytech.mes.platform.SiteProfile;
import com.wisdytech.mes.platform.config.I18nProperties;
import com.wisdytech.mes.platform.site.SiteDtos.SiteView;
import com.wisdytech.mes.platform.site.SiteDtos.UpdateSite;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Map;

/**
 * 工厂信息的业务规则。
 */
@Service
class SiteService implements SiteProfile {

    static final String ENTITY = "platform.site";

    private final SiteMapper mapper;
    private final AuditLog audit;
    private final I18nProperties i18n;

    SiteService(SiteMapper mapper, AuditLog audit, I18nProperties i18n) {
        this.mapper = mapper;
        this.audit = audit;
        this.i18n = i18n;
    }

    @Override
    @Transactional(readOnly = true)
    public SiteInfo current() {
        Site site = load();
        return new SiteInfo(site.getCode(), site.getName(), ZoneId.of(site.getTimeZone()),
                Locale.forLanguageTag(site.getDefaultLocale()));
    }

    @Transactional(readOnly = true)
    SiteView get() {
        return view(load());
    }

    @Transactional
    SiteView update(UpdateSite request) {
        Site site = load();
        if (!site.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        String timeZone = validTimeZone(request.timeZone());
        String locale = validLocale(request.defaultLocale());
        SiteView before = view(site);
        site.setCode(request.code().strip());
        site.setName(request.name().strip());
        site.setTimeZone(timeZone);
        site.setDefaultLocale(locale);
        site.setCountry(StringUtils.hasText(request.country()) ? request.country().strip().toUpperCase(Locale.ROOT) : null);
        site.setAddress(StringUtils.hasText(request.address()) ? request.address().strip() : null);
        site.setRemark(StringUtils.hasText(request.remark()) ? request.remark().strip() : null);
        site.setExt(request.ext() == null ? Map.of() : request.ext());
        if (mapper.updateById(site) == 0) {
            throw BusinessException.staleVersion();
        }
        SiteView after = view(load());
        audit.record(ENTITY, Site.ID, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    /** 只接受 IANA 时区名称（例如 Europe/Berlin），不接受 +08:00 这种固定偏移：固定偏移处理不了夏令时。 */
    private static String validTimeZone(String value) {
        String zone = value.strip();
        try {
            if (ZoneId.of(zone).getId().contains("/") || "UTC".equals(zone)) {
                return zone;
            }
        } catch (DateTimeException e) {
            // 落到下面统一报错
        }
        throw new BusinessException("platform.site.timeZoneInvalid", value);
    }

    private String validLocale(String value) {
        Locale locale = Locale.forLanguageTag(value.strip());
        if (!i18n.isSupported(locale)) {
            throw new BusinessException("platform.i18n.unsupported", value);
        }
        return locale.toLanguageTag();
    }

    private Site load() {
        Site site = mapper.selectById(Site.ID);
        if (site == null) {
            // 正常安装不会出现：工厂信息由数据库脚本创建
            throw new IllegalStateException("platform.site 缺少工厂信息，请检查数据库初始化脚本");
        }
        return site;
    }

    private SiteView view(Site s) {
        return new SiteView(s.getCode(), s.getName(), s.getTimeZone(), s.getDefaultLocale(), s.getCountry(),
                s.getAddress(), s.getRemark(), s.getExt(), s.getVersion(), s.getUpdatedBy(), s.getUpdatedAt(),
                i18n.supported().stream().map(Locale::toLanguageTag).toList());
    }
}
