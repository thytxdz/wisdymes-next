package com.wisdytech.mes.masterdata.envzone;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.AddStations;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.CoverageView;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.CreateEnvZone;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.EnvZoneView;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.Limits;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.ChoiceView;
import com.wisdytech.mes.masterdata.envzone.EnvZoneDtos.UpdateEnvZone;
import com.wisdytech.mes.masterdata.envzone.EnvZoneMappers.EnvZoneMapper;
import com.wisdytech.mes.masterdata.envzone.EnvZoneMappers.EnvZoneStationMapper;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 区域（环境区）的业务规则（2026-11-17 决策）：
 * <ul>
 *   <li>区域挂在厂区下，只能选启用的厂区；</li>
 *   <li>环境标准的下限不能大于上限；</li>
 *   <li>覆盖的工位带有效期。<b>同一个工位同一时间只能在一个区域里</b>，追溯时按生产时间查当时的区域才唯一；
 *   工位换区域时，先在旧区域"移出"，再在新区域"移入"；</li>
 *   <li>只能移入启用的、同一个厂区的工位；</li>
 *   <li>删除草稿区域时一起删掉它的覆盖记录（草稿区域还没被用到）。</li>
 * </ul>
 */
@Service
class EnvZoneService {

    static final String ENTITY = "masterdata.env_zone";

    private final EnvZoneMapper mapper;
    private final EnvZoneStationMapper coverage;
    private final AuditLog audit;
    private final JdbcClient jdbc;

    EnvZoneService(EnvZoneMapper mapper, EnvZoneStationMapper coverage, AuditLog audit, JdbcClient jdbc) {
        this.mapper = mapper;
        this.coverage = coverage;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    List<EnvZoneView> list() {
        Map<Long, Integer> counts = currentCounts();
        Map<Long, String> sites = siteNames();
        return mapper.selectList(Wrappers.<EnvZone>lambdaQuery().orderByAsc(EnvZone::getCode)).stream()
                .map(z -> view(z, sites.get(z.getSiteId()), counts.getOrDefault(z.getId(), 0))).toList();
    }

    /** 可以选的厂区（启用的）。 */
    @Transactional(readOnly = true)
    List<ChoiceView> siteOptions() {
        return jdbc.sql("""
                        select id, code, name from masterdata.plant_unit
                        where kind = 'SITE' and status = 'ACTIVE' and not deleted order by sort_order, code""")
                .query((rs, n) -> new ChoiceView(rs.getLong("id"), rs.getString("code"), rs.getString("name"), null))
                .list();
    }

    /** 可以移入这个区域的工位：同一个厂区里启用的工位。说明里带上所属产线和所在车间。 */
    @Transactional(readOnly = true)
    List<ChoiceView> stationOptions(long zoneId) {
        EnvZone zone = load(zoneId);
        return jdbc.sql("""
                        select s.id, s.code, s.name, l.name || ' / ' || w.name as description
                        from masterdata.plant_unit s
                        join masterdata.plant_unit l on l.id = s.parent_id
                        join masterdata.plant_unit a on a.id = l.parent_id
                        join masterdata.plant_unit w on w.id = s.workshop_id
                        where s.kind = 'STATION' and s.status = 'ACTIVE' and not s.deleted and a.parent_id = :site
                        order by l.sort_order, l.code, s.sort_order, s.code""")
                .param("site", zone.getSiteId())
                .query((rs, n) -> new ChoiceView(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                        rs.getString("description")))
                .list();
    }

    @Transactional(readOnly = true)
    EnvZoneView get(long id) {
        return view(load(id));
    }

    @Transactional
    EnvZoneView create(CreateEnvZone request) {
        if (existsByCode(request.code())) {
            throw BusinessException.conflict("masterdata.envZone.codeDuplicated", request.code());
        }
        checkSite(request.siteId());
        checkLimits(request.limits());
        EnvZone zone = new EnvZone();
        zone.setCode(request.code());
        zone.setSiteId(request.siteId());
        zone.setStatus(DataStatus.initial(request.activate()));
        apply(zone, request.name(), request.limits(), request.remark(), request.ext());
        completeness(zone).requireIfNotDraft(zone.getStatus());
        try {
            mapper.insert(zone);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.envZone.codeDuplicated", request.code());
        }
        EnvZoneView created = view(mapper.selectById(zone.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    EnvZoneView update(long id, UpdateEnvZone request) {
        EnvZone zone = load(id);
        if (!zone.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        EnvZoneView before = view(zone);
        if (!zone.getCode().equals(request.code())) {
            zone.getStatus().checkCodeChangeable();
            if (existsByCode(request.code())) {
                throw BusinessException.conflict("masterdata.envZone.codeDuplicated", request.code());
            }
            zone.setCode(request.code());
        }
        if (!zone.getSiteId().equals(request.siteId())) {
            if (zone.getStatus() != DataStatus.DRAFT) {
                throw new BusinessException("masterdata.envZone.siteLocked");
            }
            if (coverage.exists(Wrappers.<EnvZoneStation>lambdaQuery().eq(EnvZoneStation::getZoneId, id))) {
                throw new BusinessException("masterdata.envZone.siteHasStations");
            }
            checkSite(request.siteId());
            zone.setSiteId(request.siteId());
        }
        checkLimits(request.limits());
        apply(zone, request.name(), request.limits(), request.remark(), request.ext());
        completeness(zone).requireIfNotDraft(zone.getStatus());
        try {
            if (mapper.updateById(zone) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.envZone.codeDuplicated", request.code());
        }
        EnvZoneView after = view(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        EnvZone zone = load(id);
        zone.getStatus().checkDeletable();
        boolean usedByEquipment = jdbc.sql("""
                        select exists (select 1 from masterdata.equipment where env_zone_id = :id and not deleted)""")
                .param("id", id).query(Boolean.class).single();
        if (usedByEquipment) {
            throw BusinessException.conflict("masterdata.envZone.usedByEquipment", zone.getCode());
        }
        coverage.delete(Wrappers.<EnvZoneStation>lambdaQuery().eq(EnvZoneStation::getZoneId, id));
        mapper.deleteById(zone);
        audit.record(ENTITY, id, AuditLog.DELETE, zone.getCode(), Map.of("before", view(zone)));
    }

    /** 批量启用：所属厂区要先启用；有一条没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        Completeness.Batch batch = Completeness.batch();
        for (Long id : ids.stream().distinct().toList()) {
            EnvZone zone = load(id);
            batch.add(zone.getCode(), completeness(zone));
        }
        batch.orThrow();
        for (Long id : ids.stream().distinct().toList()) {
            EnvZone zone = load(id);
            if (zone.getStatus() == DataStatus.ACTIVE) {
                continue;
            }
            if (!"ACTIVE".equals(siteStatus(zone.getSiteId()))) {
                throw new BusinessException("masterdata.envZone.siteNotActive");
            }
            changeStatus(zone, DataStatus.ACTIVE);
        }
    }

    /** 启用前必填的字段（2026-11-17 决策）。所属厂区是区域的位置，任何时候都必填。 */
    static Completeness completeness(EnvZone z) {
        return Completeness.check().require("name", "masterdata.envZone.field.name", z.getName());
    }

    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids.stream().distinct().toList()) {
            EnvZone zone = load(id);
            if (zone.getStatus() != DataStatus.INACTIVE) {
                changeStatus(zone, zone.getStatus().deactivate());
            }
        }
    }

    // ---------- 覆盖的工位 ----------

    /** 区域覆盖过的全部工位（包括已经移出的历史记录），现在还在的排在前面。 */
    @Transactional(readOnly = true)
    List<CoverageView> stations(long zoneId) {
        load(zoneId);
        return jdbc.sql("""
                        select c.id, c.station_id, s.code as station_code, s.name as station_name,
                               l.code as line_code, l.name as line_name, c.valid_from, c.valid_to,
                               c.updated_by, c.updated_at
                        from masterdata.env_zone_station c
                        join masterdata.plant_unit s on s.id = c.station_id
                        left join masterdata.plant_unit l on l.id = s.parent_id
                        where c.zone_id = :zone
                        order by c.valid_to is not null, s.sort_order, s.code, c.valid_from desc""")
                .param("zone", zoneId)
                .query((rs, n) -> new CoverageView(rs.getLong("id"), rs.getLong("station_id"),
                        rs.getString("station_code"), rs.getString("station_name"), rs.getString("line_code"),
                        rs.getString("line_name"), rs.getObject("valid_from", OffsetDateTime.class),
                        rs.getObject("valid_to", OffsetDateTime.class), rs.getString("updated_by"),
                        rs.getObject("updated_at", OffsetDateTime.class)))
                .list();
    }

    /** 把工位移入区域。每个工位都检查：启用、同一个厂区、这段时间没有在别的区域里。 */
    @Transactional
    List<CoverageView> addStations(long zoneId, AddStations request) {
        lockCoverage();
        EnvZone zone = load(zoneId);
        OffsetDateTime from = request.validFrom() == null ? OffsetDateTime.now() : request.validFrom();
        for (Long stationId : request.stationIds().stream().distinct().toList()) {
            StationRef station = station(stationId);
            if (station == null) {
                throw new BusinessException("masterdata.envZone.stationNotFound", stationId);
            }
            if (!"ACTIVE".equals(station.status())) {
                throw new BusinessException("masterdata.envZone.stationNotActive", station.code());
            }
            if (!Objects.equals(station.siteId(), zone.getSiteId())) {
                throw new BusinessException("masterdata.envZone.stationOtherSite", station.code());
            }
            // 新记录从 from 开始、没有结束时间：和任何"结束时间为空或晚于 from"的记录都重叠
            String other = jdbc.sql("""
                            select z.code from masterdata.env_zone_station c
                            join masterdata.env_zone z on z.id = c.zone_id
                            where c.station_id = :station and (c.valid_to is null or c.valid_to > :from)
                            limit 1""")
                    .param("station", stationId).param("from", from).query(String.class).optional().orElse(null);
            if (other != null) {
                throw BusinessException.conflict("masterdata.envZone.stationInOtherZone", station.code(), other);
            }
            EnvZoneStation row = new EnvZoneStation();
            row.setZoneId(zoneId);
            row.setStationId(stationId);
            row.setValidFrom(from);
            coverage.insert(row);
            audit.record(ENTITY, zoneId, "ADD_STATION", zone.getCode(),
                    Map.of("station", station.code(), "validFrom", from));
        }
        return stations(zoneId);
    }

    /** 工位移出区域：给记录填上结束时间。 */
    @Transactional
    List<CoverageView> endCoverage(long zoneId, long coverageId, OffsetDateTime validTo) {
        lockCoverage();
        EnvZone zone = load(zoneId);
        EnvZoneStation row = loadCoverage(zoneId, coverageId);
        if (row.getValidTo() != null) {
            throw new BusinessException("masterdata.envZone.coverageEnded");
        }
        OffsetDateTime to = validTo == null ? OffsetDateTime.now() : validTo;
        if (!to.isAfter(row.getValidFrom())) {
            throw new BusinessException("masterdata.envZone.endBeforeStart");
        }
        row.setValidTo(to);
        coverage.updateById(row);
        audit.record(ENTITY, zoneId, "END_STATION", zone.getCode(),
                Map.of("station", row.getStationId(), "validFrom", row.getValidFrom(), "validTo", to));
        return stations(zoneId);
    }

    /** 删除录错的覆盖记录（审计日志里留有记录）。 */
    @Transactional
    List<CoverageView> deleteCoverage(long zoneId, long coverageId) {
        EnvZone zone = load(zoneId);
        EnvZoneStation row = loadCoverage(zoneId, coverageId);
        coverage.deleteById(row);
        audit.record(ENTITY, zoneId, "REMOVE_STATION", zone.getCode(),
                Map.of("station", row.getStationId(), "validFrom", row.getValidFrom(),
                        "validTo", String.valueOf(row.getValidTo())));
        return stations(zoneId);
    }

    // ---------- 内部 ----------

    private record StationRef(String code, String status, Long siteId) {
    }

    /** 工位和它所属的厂区（工位 → 产线 → 工段 → 厂区）。 */
    private StationRef station(long id) {
        return jdbc.sql("""
                        select s.code, s.status, a.parent_id as site_id
                        from masterdata.plant_unit s
                        join masterdata.plant_unit l on l.id = s.parent_id
                        join masterdata.plant_unit a on a.id = l.parent_id
                        where s.id = :id and s.kind = 'STATION' and not s.deleted""")
                .param("id", id)
                .query((rs, n) -> new StationRef(rs.getString("code"), rs.getString("status"),
                        rs.getObject("site_id", Long.class)))
                .optional().orElse(null);
    }

    private String siteStatus(long siteId) {
        return jdbc.sql("select status from masterdata.plant_unit where id = :id and kind = 'SITE' and not deleted")
                .param("id", siteId).query(String.class).optional().orElse(null);
    }

    private void checkSite(long siteId) {
        String status = siteStatus(siteId);
        if (status == null) {
            throw new BusinessException("masterdata.envZone.siteNotFound", siteId);
        }
        if (!"ACTIVE".equals(status)) {
            throw new BusinessException("masterdata.envZone.siteNotActive");
        }
    }

    private static void checkLimits(Limits limits) {
        if (inverted(limits.dewPointMin(), limits.dewPointMax())
                || inverted(limits.temperatureMin(), limits.temperatureMax())
                || inverted(limits.humidityMin(), limits.humidityMax())) {
            throw new BusinessException("masterdata.envZone.minAboveMax");
        }
    }

    private static boolean inverted(BigDecimal min, BigDecimal max) {
        return min != null && max != null && min.compareTo(max) > 0;
    }

    /** 移入、移出排队执行，防止两个人同时把同一个工位移进两个区域。 */
    private void lockCoverage() {
        jdbc.sql("select pg_advisory_xact_lock(hashtext('masterdata.env_zone_station'))").query().singleValue();
    }

    private void changeStatus(EnvZone zone, DataStatus next) {
        DataStatus before = zone.getStatus();
        zone.setStatus(next);
        if (mapper.updateById(zone) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, zone.getId(), AuditLog.UPDATE, zone.getCode(),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    private Map<Long, Integer> currentCounts() {
        return jdbc.sql("""
                        select zone_id, count(*) as n from masterdata.env_zone_station
                        where valid_to is null or valid_to > now() group by zone_id""")
                .query((rs, n) -> Map.entry(rs.getLong("zone_id"), rs.getInt("n"))).list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private Map<Long, String> siteNames() {
        return jdbc.sql("select id, name from masterdata.plant_unit where kind = 'SITE'")
                .query((rs, n) -> Map.entry(rs.getLong("id"), rs.getString("name"))).list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private EnvZoneView view(EnvZone zone) {
        return view(zone, siteNames().get(zone.getSiteId()), currentCounts().getOrDefault(zone.getId(), 0));
    }

    private static EnvZoneView view(EnvZone z, String siteName, int stationCount) {
        return new EnvZoneView(z.getId(), z.getCode(), z.getName(), z.getSiteId(), siteName, Limits.of(z),
                z.getStatus(), completeness(z).missingFields(), stationCount, z.getRemark(), z.getExt(), z.getVersion(), z.getUpdatedBy(),
                z.getUpdatedAt());
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<EnvZone>lambdaQuery().eq(EnvZone::getCode, code));
    }

    private EnvZone load(long id) {
        EnvZone zone = mapper.selectById(id);
        if (zone == null) {
            throw BusinessException.notFound("masterdata.envZone.notFound", id);
        }
        return zone;
    }

    private EnvZoneStation loadCoverage(long zoneId, long coverageId) {
        EnvZoneStation row = coverage.selectById(coverageId);
        if (row == null || row.getZoneId() != zoneId) {
            throw BusinessException.notFound("masterdata.envZone.coverageNotFound", coverageId);
        }
        return row;
    }

    private static void apply(EnvZone zone, String name, Limits limits, String remark,
                              Map<String, Object> ext) {
        zone.setName(StringUtils.hasText(name) ? name.strip() : null);
        zone.setDewPointMin(limits.dewPointMin());
        zone.setDewPointMax(limits.dewPointMax());
        zone.setTemperatureMin(limits.temperatureMin());
        zone.setTemperatureMax(limits.temperatureMax());
        zone.setHumidityMin(limits.humidityMin());
        zone.setHumidityMax(limits.humidityMax());
        zone.setParticleMax(limits.particleMax());
        zone.setRemark(StringUtils.hasText(remark) ? remark.strip() : null);
        zone.setExt(ext == null ? Map.of() : ext);
    }
}
