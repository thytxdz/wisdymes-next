package com.wisdytech.mes.masterdata.material;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.masterdata.material.MaterialDtos.CreateMaterial;
import com.wisdytech.mes.masterdata.material.MaterialDtos.ImportResult;
import com.wisdytech.mes.masterdata.material.MaterialDtos.MaterialSearch;
import com.wisdytech.mes.masterdata.material.MaterialDtos.MaterialView;
import com.wisdytech.mes.masterdata.material.MaterialDtos.UpdateMaterial;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * 物料的业务规则。所有写操作都在事务里完成，并同时写审计日志。
 */
@Service
class MaterialService implements MaterialCatalog {

    static final String ENTITY = "masterdata.material";

    private final MaterialMapper mapper;
    private final AuditLog audit;
    private final int maxExportRows;

    MaterialService(MaterialMapper mapper, AuditLog audit,
                    @Value("${wisdymes.excel.max-export-rows:50000}") int maxExportRows) {
        this.mapper = mapper;
        this.audit = audit;
        this.maxExportRows = maxExportRows;
    }

    @Transactional(readOnly = true)
    PageResult<MaterialView> search(MaterialSearch search) {
        Page<Material> page = mapper.selectPage(Page.of(search.page(), search.size()),
                where(search).orderByAsc(Material::getCode));
        return PageResult.of(page, MaterialView::of);
    }

    /** 导出用：不分页，但超过上限就拒绝，提示用户缩小查询范围。 */
    @Transactional(readOnly = true)
    List<MaterialView> searchAll(MaterialSearch search) {
        Long count = mapper.selectCount(where(search));
        if (count > maxExportRows) {
            throw new BusinessException("masterdata.material.exportTooMany", count, maxExportRows);
        }
        return mapper.selectList(where(search).orderByAsc(Material::getCode)).stream()
                .map(MaterialView::of).toList();
    }

    @Transactional(readOnly = true)
    MaterialView get(long id) {
        return MaterialView.of(load(id));
    }

    @Transactional
    MaterialView create(CreateMaterial request) {
        if (existsByCode(request.code())) {
            throw BusinessException.conflict("masterdata.material.codeDuplicated", request.code());
        }
        Material material = new Material();
        material.setCode(request.code());
        material.setStatus(DataStatus.initial(request.activate()));
        apply(material, request.name(), request.spec(), request.type(), request.unit(), request.remark(),
                request.ext());
        insert(material);
        MaterialView created = MaterialView.of(mapper.selectById(material.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    MaterialView update(long id, UpdateMaterial request) {
        Material material = load(id);
        if (!material.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        MaterialView before = MaterialView.of(material);
        if (!material.getCode().equals(request.code())) {
            // 草稿还没被引用过，编码可以改；启用后其他数据靠编码引用它，不能再改
            material.getStatus().checkCodeChangeable();
            if (existsByCode(request.code())) {
                throw BusinessException.conflict("masterdata.material.codeDuplicated", request.code());
            }
            material.setCode(request.code());
        }
        apply(material, request.name(), request.spec(), request.type(), request.unit(), request.remark(),
                request.ext());
        try {
            if (mapper.updateById(material) == 0) {
                // 读取之后、保存之前又被别人改了
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.material.codeDuplicated", request.code());
        }
        MaterialView after = MaterialView.of(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    /**
     * 只有草稿能删除：草稿从来没被引用过，删掉不影响任何数据。启用过的物料只能停用。
     * 删除后同一个编码可以重新创建。
     */
    @Transactional
    void delete(long id) {
        Material material = load(id);
        material.getStatus().checkDeletable();
        mapper.deleteById(material);
        audit.record(ENTITY, id, AuditLog.DELETE, material.getCode(), Map.of("before", MaterialView.of(material)));
    }

    /** 批量启用（单条也走这里）。草稿和停用的都可以启用，已经启用的跳过。 */
    @Transactional
    void activate(List<Long> ids) {
        changeStatus(ids, DataStatus::activate);
    }

    /** 批量停用。停用后新数据选不到它，已经引用它的历史数据照常显示。 */
    @Transactional
    void deactivate(List<Long> ids) {
        changeStatus(ids, DataStatus::deactivate);
    }

    private void changeStatus(List<Long> ids, UnaryOperator<DataStatus> change) {
        for (Long id : ids.stream().distinct().toList()) {
            Material material = load(id);
            DataStatus before = material.getStatus();
            DataStatus after = change.apply(before);
            if (before == after) {
                continue;
            }
            material.setStatus(after);
            if (mapper.updateById(material) == 0) {
                throw BusinessException.staleVersion();
            }
            audit.record(ENTITY, id, AuditLog.UPDATE, material.getCode(),
                    Map.of("before", Map.of("status", before), "after", Map.of("status", after)));
        }
    }

    /**
     * 导入时按编码新增或更新。调用前所有行都已经校验通过。
     * 新增的物料按 {@code activate} 决定是草稿还是直接启用；已有的物料只更新字段，不改状态。
     */
    @Transactional
    ImportResult upsert(List<CreateMaterial> rows, boolean activate) {
        List<String> codes = rows.stream().map(CreateMaterial::code).toList();
        Map<String, Material> existing = new HashMap<>();
        for (int from = 0; from < codes.size(); from += 1000) {
            List<String> chunk = codes.subList(from, Math.min(from + 1000, codes.size()));
            mapper.selectList(Wrappers.<Material>lambdaQuery().in(Material::getCode, chunk))
                    .forEach(m -> existing.put(m.getCode(), m));
        }
        int created = 0;
        int updated = 0;
        for (CreateMaterial row : rows) {
            Material material = existing.get(row.code());
            boolean isNew = material == null;
            if (isNew) {
                material = new Material();
                material.setCode(row.code());
                material.setStatus(DataStatus.initial(activate));
            }
            apply(material, row.name(), row.spec(), row.type(), row.unit(), row.remark(),
                    isNew ? null : material.getExt());
            if (isNew) {
                insert(material);
                created++;
            } else if (mapper.updateById(material) == 0) {
                throw BusinessException.staleVersion();
            } else {
                updated++;
            }
        }
        audit.record(ENTITY, null, AuditLog.IMPORT, created + "/" + updated,
                Map.of("created", created, "updated", updated));
        return new ImportResult(created, updated, List.of());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MaterialInfo> findByCode(String code) {
        return Optional.ofNullable(mapper.selectOne(Wrappers.<Material>lambdaQuery().eq(Material::getCode, code)))
                .map(m -> new MaterialInfo(m.getId(), m.getCode(), m.getName(), m.getSpec(),
                        m.getMaterialType().name(), m.getUnit(), m.getStatus()));
    }

    private Material load(long id) {
        Material material = mapper.selectById(id);
        if (material == null) {
            throw BusinessException.notFound("masterdata.material.notFound", id);
        }
        return material;
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<Material>lambdaQuery().eq(Material::getCode, code));
    }

    private void insert(Material material) {
        try {
            mapper.insert(material);
        } catch (DuplicateKeyException e) {
            // 两个人同时新建同一个编码，数据库唯一索引兜底
            throw BusinessException.conflict("masterdata.material.codeDuplicated", material.getCode());
        }
    }

    private static void apply(Material material, String name, String spec, MaterialType type, String unit,
                              String remark, Map<String, Object> ext) {
        material.setName(name.strip());
        material.setSpec(StringUtils.hasText(spec) ? spec.strip() : null);
        material.setMaterialType(type);
        material.setUnit(unit.strip());
        material.setRemark(StringUtils.hasText(remark) ? remark.strip() : null);
        material.setExt(ext == null ? Map.of() : ext);
    }

    private static LambdaQueryWrapper<Material> where(MaterialSearch search) {
        String keyword = StringUtils.hasText(search.keyword()) ? search.keyword().strip() : null;
        return Wrappers.<Material>lambdaQuery()
                .and(keyword != null, w -> w.like(Material::getCode, keyword).or().like(Material::getName, keyword))
                .eq(search.type() != null, Material::getMaterialType, search.type())
                .eq(search.status() != null, Material::getStatus, search.status());
    }
}
