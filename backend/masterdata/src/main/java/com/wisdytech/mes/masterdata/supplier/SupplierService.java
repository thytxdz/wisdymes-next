package com.wisdytech.mes.masterdata.supplier;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wisdytech.mes.masterdata.supplier.SupplierDtos.CreateSupplier;
import com.wisdytech.mes.masterdata.supplier.SupplierDtos.SupplierSearch;
import com.wisdytech.mes.masterdata.supplier.SupplierDtos.SupplierView;
import com.wisdytech.mes.masterdata.supplier.SupplierDtos.UpdateSupplier;
import com.wisdytech.mes.masterdata.supplier.SupplierDtos.SupplierOption;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 供应商的业务规则：照物料样板写（编码重复检查、乐观锁、软删除、数据状态、启用前必填、审计日志）。
 * 名称和供应商类型（至少一个）是"启用前必填"；国家 / 地区统一存大写的两位字母代码。
 * 供应商类型是系统字典、可以多选（2026-11-18 决策）；去掉某个类型时，已经关联的物料不受影响。
 */
@Service
class SupplierService {

    static final String ENTITY = "masterdata.supplier";

    private final SupplierMapper mapper;
    private final AuditLog audit;
    private final SupplierTypes types;

    SupplierService(SupplierMapper mapper, AuditLog audit, SupplierTypes types) {
        this.mapper = mapper;
        this.audit = audit;
        this.types = types;
    }

    @Transactional(readOnly = true)
    PageResult<SupplierView> search(SupplierSearch search) {
        Page<Supplier> page = mapper.selectPage(Page.of(search.page(), search.size()),
                where(search).orderByAsc(Supplier::getCode));
        Map<Long, List<SupplierType>> typeMap = types.of(page.getRecords().stream().map(Supplier::getId).toList());
        return PageResult.of(page, x -> SupplierView.of(x, typeMap.getOrDefault(x.getId(), List.of())));
    }

    @Transactional(readOnly = true)
    SupplierView get(long id) {
        return view(load(id));
    }

    @Transactional
    SupplierView create(CreateSupplier r) {
        if (existsByCode(r.code())) {
            throw BusinessException.conflict("masterdata.supplier.codeDuplicated", r.code());
        }
        Supplier x = new Supplier();
        x.setCode(r.code());
        x.setStatus(DataStatus.initial(r.activate()));
        x.setName(text(r.name()));
        x.setShortName(text(r.shortName()));
        x.setCountry(country(r.country()));
        x.setAddress(text(r.address()));
        x.setContactName(text(r.contactName()));
        x.setContactPhone(text(r.contactPhone()));
        x.setContactEmail(text(r.contactEmail()));
        x.setRemark(text(r.remark()));
        x.setExt(r.ext() == null ? Map.of() : r.ext());
        List<SupplierType> wanted = distinct(r.supplierTypes());
        completeness(x, wanted).requireIfNotDraft(x.getStatus());
        try {
            mapper.insert(x);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.supplier.codeDuplicated", r.code());
        }
        types.replace(x.getId(), wanted);
        SupplierView created = view(mapper.selectById(x.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    SupplierView update(long id, UpdateSupplier r) {
        Supplier x = load(id);
        if (!x.getVersion().equals(r.version())) {
            throw BusinessException.staleVersion();
        }
        SupplierView before = view(x);
        if (!x.getCode().equals(r.code())) {
            x.getStatus().checkCodeChangeable();
            if (existsByCode(r.code())) {
                throw BusinessException.conflict("masterdata.supplier.codeDuplicated", r.code());
            }
            x.setCode(r.code());
        }
        x.setName(text(r.name()));
        x.setShortName(text(r.shortName()));
        x.setCountry(country(r.country()));
        x.setAddress(text(r.address()));
        x.setContactName(text(r.contactName()));
        x.setContactPhone(text(r.contactPhone()));
        x.setContactEmail(text(r.contactEmail()));
        x.setRemark(text(r.remark()));
        x.setExt(r.ext() == null ? Map.of() : r.ext());
        List<SupplierType> wanted = distinct(r.supplierTypes());
        completeness(x, wanted).requireIfNotDraft(x.getStatus());
        try {
            if (mapper.updateById(x) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.supplier.codeDuplicated", r.code());
        }
        types.replace(id, wanted);
        SupplierView after = view(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        Supplier x = load(id);
        x.getStatus().checkDeletable();
        SupplierView before = view(x);
        mapper.deleteById(x);
        audit.record(ENTITY, id, AuditLog.DELETE, x.getCode(), Map.of("before", before));
    }

    /** 批量启用：有一条没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        List<Supplier> targets = ids.stream().distinct().map(this::load).toList();
        Completeness.Batch batch = Completeness.batch();
        Map<Long, List<SupplierType>> typeMap = types.of(targets.stream().map(Supplier::getId).toList());
        targets.forEach(x -> batch.add(x.getCode(), completeness(x, typeMap.getOrDefault(x.getId(), List.of()))));
        batch.orThrow();
        for (Supplier x : targets) {
            if (x.getStatus() != DataStatus.ACTIVE) {
                changeStatus(x, DataStatus.ACTIVE);
            }
        }
    }

    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids.stream().distinct().toList()) {
            Supplier x = load(id);
            if (x.getStatus() != DataStatus.INACTIVE) {
                changeStatus(x, x.getStatus().deactivate());
            }
        }
    }

    /** 选择用：启用的供应商，按编码排好；传了类型就只要有这个类型的。 */
    @Transactional(readOnly = true)
    List<SupplierOption> options(SupplierType type) {
        List<Long> ids = type == null ? null : types.suppliersOf(type);
        if (ids != null && ids.isEmpty()) {
            return List.of();
        }
        List<Supplier> found = mapper.selectList(Wrappers.<Supplier>lambdaQuery().eq(Supplier::getStatus, DataStatus.ACTIVE)
                .in(ids != null, Supplier::getId, ids).orderByAsc(Supplier::getCode));
        Map<Long, List<SupplierType>> typeMap = types.of(found.stream().map(Supplier::getId).toList());
        return found.stream().map(s -> new SupplierOption(s.getId(), s.getCode(), s.getName(), s.getShortName(),
                typeMap.getOrDefault(s.getId(), List.of()))).toList();
    }

    /** 启用前必填：名称、供应商类型（至少一个）。 */
    static Completeness completeness(Supplier x, List<SupplierType> supplierTypes) {
        return Completeness.check().require("name", "masterdata.supplier.field.name", x.getName())
                .require("supplierTypes", "masterdata.supplier.field.supplierTypes", supplierTypes);
    }

    private SupplierView view(Supplier x) {
        return SupplierView.of(x, types.of(x.getId()));
    }

    private static List<SupplierType> distinct(Collection<SupplierType> values) {
        return values == null ? List.of() : values.stream().filter(java.util.Objects::nonNull).distinct().sorted().toList();
    }

    private void changeStatus(Supplier x, DataStatus next) {
        DataStatus before = x.getStatus();
        x.setStatus(next);
        if (mapper.updateById(x) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, x.getId(), AuditLog.UPDATE, x.getCode(),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    private LambdaQueryWrapper<Supplier> where(SupplierSearch search) {
        String keyword = StringUtils.hasText(search.keyword()) ? search.keyword().strip() : null;
        return Wrappers.<Supplier>lambdaQuery()
                .and(keyword != null, w -> w.like(Supplier::getCode, keyword).or().like(Supplier::getName, keyword)
                        .or().like(Supplier::getShortName, keyword))
                .in(search.supplierType() != null, Supplier::getId, typeFilter(search.supplierType()))
                .eq(search.status() != null, Supplier::getStatus, search.status());
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<Supplier>lambdaQuery().eq(Supplier::getCode, code));
    }

    private Supplier load(long id) {
        Supplier x = mapper.selectById(id);
        if (x == null) {
            throw BusinessException.notFound("masterdata.supplier.notFound", id);
        }
        return x;
    }

    /** 有这个类型的供应商 ID；一个都没有时放一个不存在的 ID，让查询结果为空。 */
    private List<Long> typeFilter(SupplierType type) {
        if (type == null) {
            return List.of();
        }
        List<Long> ids = types.suppliersOf(type);
        return ids.isEmpty() ? List.of(-1L) : ids;
    }

    private static String country(String value) {
        return StringUtils.hasText(value) ? value.strip().toUpperCase(Locale.ROOT) : null;
    }

    private static String text(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
