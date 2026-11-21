package com.wisdytech.mes.masterdata.uom;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.masterdata.uom.UomDtos.CreateUom;
import com.wisdytech.mes.masterdata.uom.UomDtos.UomOption;
import com.wisdytech.mes.masterdata.uom.UomDtos.UomView;
import com.wisdytech.mes.masterdata.uom.UomDtos.UpdateUom;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 计量单位的业务规则（2026-11-17 决策）：
 * <ul>
 *   <li>编码、类别、换算系数只有草稿能改：启用后物料和单据已经按它换算过，改了会让历史数量对不上；</li>
 *   <li>包装类（卷、桶、箱……）没有通用换算系数，其他类别必须有；</li>
 *   <li>名称、类别、换算系数是"启用前必填"；</li>
 *   <li>还有启用的物料在用（基本单位、默认单位、物料换算）时不能停用。</li>
 * </ul>
 */
@Service
class UomService {

    static final String ENTITY = "masterdata.uom";

    private final UomMapper mapper;
    private final AuditLog audit;
    private final JdbcClient jdbc;

    UomService(UomMapper mapper, AuditLog audit, JdbcClient jdbc) {
        this.mapper = mapper;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    List<UomView> list() {
        return mapper.selectList(Wrappers.<Uom>lambdaQuery().orderByAsc(Uom::getCategory).orderByAsc(Uom::getFactor)
                .orderByAsc(Uom::getCode)).stream().map(UomService::view).toList();
    }

    /** 下拉框用：启用的单位，按类别、大小排好。 */
    @Transactional(readOnly = true)
    List<UomOption> options() {
        return mapper.selectList(Wrappers.<Uom>lambdaQuery().eq(Uom::getStatus, DataStatus.ACTIVE)
                        .orderByAsc(Uom::getCategory).orderByAsc(Uom::getFactor).orderByAsc(Uom::getCode))
                .stream().map(u -> new UomOption(u.getCode(), strings(u.getNames()), u.getCategory(), u.getDecimals()))
                .toList();
    }

    @Transactional(readOnly = true)
    UomView get(long id) {
        return view(load(id));
    }

    @Transactional
    UomView create(CreateUom request) {
        if (existsByCode(request.code())) {
            throw BusinessException.conflict("masterdata.uom.codeDuplicated", request.code());
        }
        Uom uom = new Uom();
        uom.setCode(request.code());
        uom.setStatus(DataStatus.initial(request.activate()));
        uom.setCategory(request.category());
        uom.setFactor(factorFor(request.category(), request.factor()));
        apply(uom, request.names(), request.decimals() == null ? 3 : request.decimals(), request.standardCode(),
                request.remark(), request.ext());
        completeness(uom).requireIfNotDraft(uom.getStatus());
        try {
            mapper.insert(uom);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.uom.codeDuplicated", request.code());
        }
        UomView created = view(mapper.selectById(uom.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    UomView update(long id, UpdateUom request) {
        Uom uom = load(id);
        if (!uom.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        UomView before = view(uom);
        if (!uom.getCode().equals(request.code())) {
            uom.getStatus().checkCodeChangeable();
            if (existsByCode(request.code())) {
                throw BusinessException.conflict("masterdata.uom.codeDuplicated", request.code());
            }
            uom.setCode(request.code());
        }
        BigDecimal factor = factorFor(request.category(), request.factor());
        boolean conversionChanged = uom.getCategory() != request.category()
                || !sameNumber(uom.getFactor(), factor);
        if (conversionChanged) {
            if (uom.getStatus() != DataStatus.DRAFT) {
                throw new BusinessException("masterdata.uom.conversionLocked");
            }
            uom.setCategory(request.category());
            uom.setFactor(factor);
        }
        apply(uom, request.names(), request.decimals(), request.standardCode(), request.remark(), request.ext());
        completeness(uom).requireIfNotDraft(uom.getStatus());
        try {
            if (mapper.updateById(uom) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.uom.codeDuplicated", request.code());
        }
        UomView after = view(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        Uom uom = load(id);
        uom.getStatus().checkDeletable();
        if (usedByMaterials(uom.getCode(), false)) {
            throw BusinessException.conflict("masterdata.uom.inUse", uom.getCode());
        }
        mapper.deleteById(uom);
        audit.record(ENTITY, id, AuditLog.DELETE, uom.getCode(), Map.of("before", view(uom)));
    }

    /** 批量启用：有一个没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        List<Uom> targets = ids.stream().distinct().map(this::load).toList();
        Completeness.Batch batch = Completeness.batch();
        targets.forEach(u -> batch.add(u.getCode(), completeness(u)));
        batch.orThrow();
        for (Uom uom : targets) {
            if (uom.getStatus() != DataStatus.ACTIVE) {
                changeStatus(uom, DataStatus.ACTIVE);
            }
        }
    }

    /** 批量停用：还有启用的物料在用的单位不能停用。 */
    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids.stream().distinct().toList()) {
            Uom uom = load(id);
            if (uom.getStatus() == DataStatus.INACTIVE) {
                continue;
            }
            DataStatus next = uom.getStatus().deactivate();
            if (usedByMaterials(uom.getCode(), true)) {
                throw BusinessException.conflict("masterdata.uom.usedByActive", uom.getCode());
            }
            changeStatus(uom, next);
        }
    }

    /** 启用前必填的字段：名称、类别；不是包装类的还要有换算系数。 */
    static Completeness completeness(Uom u) {
        Completeness check = Completeness.check()
                .require("names", "masterdata.uom.field.names", u.getNames())
                .require("category", "masterdata.uom.field.category", u.getCategory());
        if (u.getCategory() != null && u.getCategory() != UomCategory.PACKAGE) {
            check.require("factor", "masterdata.uom.field.factor", u.getFactor());
        }
        return check;
    }

    // ---------- 内部 ----------

    /** 物料（基本单位、两个默认单位、物料换算）有没有在用这个单位；onlyActive 为真时只看启用的物料。 */
    private boolean usedByMaterials(String code, boolean onlyActive) {
        String status = onlyActive ? " and m.status = 'ACTIVE'" : "";
        return jdbc.sql("""
                        select exists (
                            select 1 from masterdata.material m
                            where not m.deleted%s and (m.unit = :code or m.stock_unit = :code or m.bom_unit = :code
                                or exists (select 1 from masterdata.material_uom c
                                           where c.material_id = m.id and c.uom_code = :code)))"""
                        .formatted(status))
                .param("code", code).query(Boolean.class).single();
    }

    /** 包装类没有通用换算系数，填了也不保存。 */
    private static BigDecimal factorFor(UomCategory category, BigDecimal factor) {
        return category == UomCategory.PACKAGE ? null : factor;
    }

    private static boolean sameNumber(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    private void changeStatus(Uom uom, DataStatus next) {
        DataStatus before = uom.getStatus();
        uom.setStatus(next);
        if (mapper.updateById(uom) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, uom.getId(), AuditLog.UPDATE, uom.getCode(),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<Uom>lambdaQuery().eq(Uom::getCode, code));
    }

    private Uom load(long id) {
        Uom uom = mapper.selectById(id);
        if (uom == null) {
            throw BusinessException.notFound("masterdata.uom.notFound", id);
        }
        return uom;
    }

    private static void apply(Uom uom, Map<String, String> names, int decimals, String standardCode, String remark,
                              Map<String, Object> ext) {
        Map<String, Object> clean = new LinkedHashMap<>();
        names.forEach((tag, name) -> {
            if (StringUtils.hasText(name)) {
                clean.put(tag, name.strip());
            }
        });
        uom.setNames(clean);
        uom.setDecimals(decimals);
        uom.setStandardCode(StringUtils.hasText(standardCode) ? standardCode.strip() : null);
        uom.setRemark(StringUtils.hasText(remark) ? remark.strip() : null);
        uom.setExt(ext == null ? Map.of() : ext);
    }

    private static Map<String, String> strings(Map<String, Object> names) {
        Map<String, String> result = new LinkedHashMap<>();
        if (names != null) {
            names.forEach((k, v) -> result.put(k, Objects.toString(v, "")));
        }
        return result;
    }

    private static UomView view(Uom u) {
        return new UomView(u.getId(), u.getCode(), strings(u.getNames()), u.getCategory(), u.getFactor(),
                u.getDecimals(), u.getStandardCode(), u.getStatus(), completeness(u).missingFields(), u.getRemark(),
                u.getExt(), u.getVersion(), u.getUpdatedBy(), u.getUpdatedAt());
    }
}
