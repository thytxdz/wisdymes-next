package com.wisdytech.mes.production.feeding;

import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.masterdata.OperationCatalog;
import com.wisdytech.mes.masterdata.PlantDirectory;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.SystemConfig;
import com.wisdytech.mes.production.activation.ProductionDeclarations;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckCode;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckLevel;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckRecordSearch;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckRecordView;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckResult;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckSetting;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 投料校验（2026-11-26）：每个校验项按系统配置"拦截 / 提醒 / 关闭"处理；没通过的写投料拦截记录。
 * 拦截的记录用单独的事务保存：上料被拒绝（事务回滚）时记录也留得下来。
 */
@Service
class FeedCheckService {

    private final JdbcClient jdbc;
    private final SystemConfig config;
    private final MessageSource messages;
    private final MaterialCatalog materials;
    private final PlantDirectory plants;
    private final OperationCatalog operations;

    FeedCheckService(JdbcClient jdbc, SystemConfig config, MessageSource messages, MaterialCatalog materials,
                     PlantDirectory plants, OperationCatalog operations) {
        this.jdbc = jdbc;
        this.config = config;
        this.messages = messages;
        this.materials = materials;
        this.plants = plants;
        this.operations = operations;
    }

    /** 一次校验失败（还没决定级别） */
    record Failure(CheckCode code, Object... args) {
    }

    /** 记录里除了校验结果以外的信息 */
    record Where(Long pointId, String pointCode, Long equipmentId, String equipmentCode, Long lineId,
                 Long operationId, Long lotId, String lotNo, Long materialId, String batchCode, Long workOrderId) {
    }

    /** 校验项现在的级别：固定的永远拦截；其他按系统配置，关闭的返回空 */
    Optional<CheckLevel> level(CheckCode code) {
        if (code.fixed()) {
            return Optional.of(CheckLevel.BLOCK);
        }
        String mode = config.text(ProductionDeclarations.feedCheckKey(code.name()));
        return "OFF".equals(mode) ? Optional.empty() : Optional.of(CheckLevel.valueOf(mode));
    }

    List<CheckSetting> settings() {
        return Arrays.stream(CheckCode.values())
                .map(c -> new CheckSetting(c, c.fixed() ? "BLOCK"
                        : config.text(ProductionDeclarations.feedCheckKey(c.name())), c.fixed()))
                .toList();
    }

    /** 按设置给失败定级别（关闭的去掉），并翻译成当前语言的提示 */
    List<CheckResult> grade(List<Failure> failures) {
        return failures.stream()
                .flatMap(f -> level(f.code()).stream().map(l -> new CheckResult(f.code(), l, message(f))))
                .toList();
    }

    String message(Failure f) {
        String key = "production.feeding.check." + f.code().name();
        return messages.getMessage(key, f.args(), key, LocaleContextHolder.getLocale());
    }

    /** 在当前事务里写记录（上料成功时的"提醒"） */
    @Transactional
    void record(List<CheckResult> results, Where where) {
        insert(results, where);
    }

    /** 用单独的事务写记录（上料被拦下时，外面的事务会回滚） */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void recordSeparately(List<CheckResult> results, Where where) {
        insert(results, where);
    }

    private void insert(List<CheckResult> results, Where w) {
        String user = CurrentUser.username();
        for (CheckResult r : results) {
            jdbc.sql("""
                            insert into production.feed_check_record (level, check_code, message, action,
                                feeding_point_id, point_code, equipment_id, equipment_code, line_id, operation_id,
                                lot_id, lot_no, material_id, batch_code, work_order_id, created_by, created_at)
                            values (:level, :code, :msg, 'LOAD', :p, :pc, :e, :ec, :line, :op, :lot, :lotNo, :m,
                                :batch, :wo, :u, now())""")
                    .param("level", r.level().name()).param("code", r.code().name())
                    .param("msg", truncate(r.message(), 1000)).param("p", w.pointId()).param("pc", w.pointCode())
                    .param("e", w.equipmentId()).param("ec", w.equipmentCode()).param("line", w.lineId())
                    .param("op", w.operationId()).param("lot", w.lotId()).param("lotNo", truncate(w.lotNo(), 100))
                    .param("m", w.materialId()).param("batch", w.batchCode()).param("wo", w.workOrderId())
                    .param("u", user).update();
        }
    }

    @Transactional(readOnly = true)
    PageResult<CheckRecordView> search(CheckRecordSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        String k = StringUtils.hasText(s.keyword()) ? "%" + s.keyword().strip().toUpperCase() + "%" : null;
        String where = " where (cast(:level as text) is null or level = :level)"
                + " and (cast(:code as text) is null or check_code = :code)"
                + " and (cast(:from as timestamptz) is null or created_at >= :from)"
                + " and (cast(:to as timestamptz) is null or created_at < :to)"
                + " and (cast(:k as text) is null or upper(coalesce(point_code, '')) like :k"
                + " or upper(coalesce(lot_no, '')) like :k or upper(coalesce(equipment_code, '')) like :k)";
        Map<String, Object> params = new HashMap<>();
        params.put("level", s.level() == null ? null : s.level().name());
        params.put("code", s.checkCode() == null ? null : s.checkCode().name());
        params.put("from", s.from());
        params.put("to", s.to());
        params.put("k", k);
        long total = jdbc.sql("select count(*) from production.feed_check_record" + where).params(params)
                .query(Long.class).single();
        Map<Long, PlantDirectory.LineRef> lines = plants.lines().stream()
                .collect(Collectors.toMap(PlantDirectory.LineRef::id, l -> l));
        Map<Long, OperationCatalog.OperationRef> ops = operations.refs().stream()
                .collect(Collectors.toMap(OperationCatalog.OperationRef::id, o -> o));
        Map<Long, Optional<MaterialInfo>> cache = new HashMap<>();
        List<CheckRecordView> items = jdbc.sql("""
                        select id, level, check_code, message, action, point_code, equipment_code, line_id,
                            operation_id, lot_no, material_id, batch_code, created_by, created_at
                        from production.feed_check_record""" + where
                        + " order by created_at desc, id desc limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query((rs, i) -> {
                    Long lineId = (Long) rs.getObject(8);
                    Long opId = (Long) rs.getObject(9);
                    Long materialId = (Long) rs.getObject(11);
                    Optional<MaterialInfo> m = materialId == null ? Optional.empty()
                            : cache.computeIfAbsent(materialId, materials::findById);
                    PlantDirectory.LineRef line = lineId == null ? null : lines.get(lineId);
                    OperationCatalog.OperationRef op = opId == null ? null : ops.get(opId);
                    return new CheckRecordView(rs.getLong(1), CheckLevel.valueOf(rs.getString(2)),
                            CheckCode.valueOf(rs.getString(3)), rs.getString(4), rs.getString(5), rs.getString(6),
                            rs.getString(7), lineId, line == null ? null : (line.name() == null ? line.code()
                            : line.name()), opId, op == null ? null : op.code(), rs.getString(10), materialId,
                            m.map(MaterialInfo::code).orElse(null), m.map(MaterialInfo::name).orElse(null),
                            rs.getString(12), rs.getString(13), rs.getObject(14, OffsetDateTime.class));
                })
                .list();
        return new PageResult<>(items, total, page, size);
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
