package com.wisdytech.mes.equipment.history;

import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.PageResult;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 资产履历（2026-11-26）：设备和工装上发生过的事。各业务在自己的事务里调用 {@link #record}，只能新增。
 */
@Service
public class AssetEvents {

    public enum AssetType { EQUIPMENT, TOOLING }

    public enum EventType {
        INSTALL, REMOVE, SCRAP, INSPECTION_DONE, MAINTENANCE_DONE, CALIBRATION_DONE, REPAIR_REPORTED, REPAIR_CLOSED,
        REPAIR_CANCELLED
    }

    /**
     * @param assetCode 资产编码，模糊匹配
     * @param from      发生日期（含）
     * @param to        发生日期（含）
     */
    public record AssetEventSearch(AssetType assetType, Long assetId, String assetCode, EventType eventType,
                                   LocalDate from, LocalDate to, Integer page, Integer size) {
    }

    @Schema(name = "AssetEventView")
    public record AssetEventView(long id, AssetType assetType, long assetId, String assetCode, EventType eventType,
                                 String refType, Long refId, String refCode, String summary, String actor,
                                 OffsetDateTime occurredAt) {
    }

    private final JdbcClient jdbc;

    AssetEvents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 记一条履历（当前用户、当前时间） */
    public void record(AssetType assetType, long assetId, String assetCode, EventType eventType, String refType,
                       Long refId, String refCode, String summary) {
        jdbc.sql("""
                        insert into equipment.asset_event (asset_type, asset_id, asset_code, event_type, ref_type, ref_id,
                            ref_code, summary, actor, occurred_at)
                        values (:t, :a, :c, :e, :rt, :ri, :rc, :s, :u, now())""")
                .param("t", assetType.name()).param("a", assetId).param("c", assetCode).param("e", eventType.name())
                .param("rt", refType).param("ri", refId).param("rc", refCode)
                .param("s", summary == null || summary.length() <= 500 ? summary : summary.substring(0, 500))
                .param("u", CurrentUser.username()).update();
    }

    @Transactional(readOnly = true)
    public PageResult<AssetEventView> search(AssetEventSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        ZoneId zone = ZoneId.systemDefault();
        Map<String, Object> params = new HashMap<>();
        params.put("t", s.assetType() == null ? null : s.assetType().name());
        params.put("a", s.assetId());
        params.put("c", StringUtils.hasText(s.assetCode()) ? "%" + s.assetCode().strip().toUpperCase() + "%" : null);
        params.put("e", s.eventType() == null ? null : s.eventType().name());
        params.put("from", s.from() == null ? null : s.from().atStartOfDay(zone).toOffsetDateTime());
        params.put("to", s.to() == null ? null : s.to().plusDays(1).atStartOfDay(zone).toOffsetDateTime());
        String where = " " + " " + """
                 where (cast(:t as text) is null or asset_type = :t)
                   and (cast(:a as bigint) is null or asset_id = :a)
                   and (cast(:c as text) is null or upper(asset_code) like :c)
                   and (cast(:e as text) is null or event_type = :e)
                   and (cast(:from as timestamptz) is null or occurred_at >= :from)
                   and (cast(:to as timestamptz) is null or occurred_at < :to)""";
        long total = jdbc.sql("select count(*) from equipment.asset_event" + where).params(params)
                .query(Long.class).single();
        List<AssetEventView> items = jdbc.sql("""
                        select id, asset_type, asset_id, asset_code, event_type, ref_type, ref_id, ref_code, summary,
                            actor, occurred_at from equipment.asset_event""" + where + " " + """
                         order by occurred_at desc, id desc limit :size offset :offset""")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query((rs, i) -> new AssetEventView(rs.getLong(1), AssetType.valueOf(rs.getString(2)), rs.getLong(3),
                        rs.getString(4), EventType.valueOf(rs.getString(5)), rs.getString(6), (Long) rs.getObject(7),
                        rs.getString(8), rs.getString(9), rs.getString(10), rs.getObject(11, OffsetDateTime.class)))
                .list();
        return new PageResult<>(items, total, page, size);
    }
}
