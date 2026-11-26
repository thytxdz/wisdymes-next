package com.wisdytech.mes.masterdata.material;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.masterdata.material.MaterialDtos.Conversion;
import com.wisdytech.mes.masterdata.material.MaterialDtos.CreateMaterial;
import com.wisdytech.mes.masterdata.material.MaterialDtos.ImportResult;
import com.wisdytech.mes.masterdata.material.MaterialDtos.MaterialSearch;
import com.wisdytech.mes.masterdata.material.MaterialDtos.MaterialView;
import com.wisdytech.mes.masterdata.material.MaterialDtos.UpdateMaterial;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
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
    private final MaterialUomMapper conversionMapper;
    private final MaterialUnits units;
    private final MaterialGroups groups;
    private final MaterialSuppliers suppliers;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final int maxExportRows;

    MaterialService(MaterialMapper mapper, MaterialUomMapper conversionMapper, MaterialUnits units,
                    MaterialGroups groups, MaterialSuppliers suppliers, AuditLog audit, JdbcClient jdbc,
                    @Value("${wisdymes.excel.max-export-rows:50000}") int maxExportRows) {
        this.mapper = mapper;
        this.conversionMapper = conversionMapper;
        this.units = units;
        this.groups = groups;
        this.suppliers = suppliers;
        this.audit = audit;
        this.jdbc = jdbc;
        this.maxExportRows = maxExportRows;
    }

    @Transactional(readOnly = true)
    PageResult<MaterialView> search(MaterialSearch search) {
        Page<Material> page = mapper.selectPage(Page.of(search.page(), search.size()),
                where(search).orderByAsc(Material::getCode));
        Map<Long, List<Conversion>> conversions = conversionsOf(page.getRecords());
        Map<Long, MaterialGroups.GroupRef> groupNames = groupsOf(page.getRecords());
        Map<Long, List<MaterialSuppliers.SupplierRef>> supplierMap =
                suppliers.of(page.getRecords().stream().map(Material::getId).toList());
        return PageResult.of(page, m -> MaterialView.of(m, groupNames.get(m.getGroupId()),
                conversions.getOrDefault(m.getId(), List.of()), supplierMap.getOrDefault(m.getId(), List.of())));
    }

    /** 导出用：不分页，但超过上限就拒绝，提示用户缩小查询范围。 */
    @Transactional(readOnly = true)
    List<MaterialView> searchAll(MaterialSearch search) {
        Long count = mapper.selectCount(where(search));
        if (count > maxExportRows) {
            throw new BusinessException("masterdata.material.exportTooMany", count, maxExportRows);
        }
        List<Material> materials = mapper.selectList(where(search).orderByAsc(Material::getCode));
        Map<Long, List<Conversion>> conversions = conversionsOf(materials);
        Map<Long, MaterialGroups.GroupRef> groupNames = groupsOf(materials);
        Map<Long, List<MaterialSuppliers.SupplierRef>> supplierMap =
                suppliers.of(materials.stream().map(Material::getId).toList());
        return materials.stream().map(m -> MaterialView.of(m, groupNames.get(m.getGroupId()),
                conversions.getOrDefault(m.getId(), List.of()), supplierMap.getOrDefault(m.getId(), List.of()))).toList();
    }

    @Transactional(readOnly = true)
    MaterialView get(long id) {
        return view(load(id));
    }

    @Transactional
    MaterialView create(CreateMaterial request) {
        if (existsByCode(request.code())) {
            throw BusinessException.conflict("masterdata.material.codeDuplicated", request.code());
        }
        Material material = new Material();
        material.setCode(request.code());
        material.setStatus(DataStatus.initial(request.activate()));
        apply(material, request.name(), request.spec(), request.revision(), request.unit(), request.remark(), request.ext());
        applyGroup(material, request.groupId(), null);
        applyDefaultUnits(material, request.stockUnit(), request.bomUnit());
        Map<String, BigDecimal> conversions = conversionMap(request.conversions());
        completeness(material).requireIfNotDraft(material.getStatus());
        checkGroupActive(material, material.getStatus());
        units.check(material, conversions);
        insert(material);
        saveConversions(material.getId(), conversions);
        suppliers.replace(material.getId(), material.getMaterialType(), request.supplierIds());
        MaterialView created = view(mapper.selectById(material.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    MaterialView update(long id, UpdateMaterial request) {
        Material material = load(id);
        if (!material.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        MaterialView before = view(material);
        String oldUnit = material.getUnit();
        MaterialType oldType = material.getMaterialType();
        if (!material.getCode().equals(request.code())) {
            // 草稿还没被引用过，编码可以改；启用后其他数据靠编码引用它，不能再改
            material.getStatus().checkCodeChangeable();
            if (existsByCode(request.code())) {
                throw BusinessException.conflict("masterdata.material.codeDuplicated", request.code());
            }
            material.setCode(request.code());
        }
        apply(material, request.name(), request.spec(), request.revision(), request.unit(), request.remark(), request.ext());
        applyGroup(material, request.groupId(), oldType);
        applyDefaultUnits(material, request.stockUnit(), request.bomUnit());
        Map<String, BigDecimal> conversions = request.conversions() == null
                ? currentConversions(id) : conversionMap(request.conversions());
        // 启用、停用的物料改完也必须是完整的；草稿随便
        completeness(material).requireIfNotDraft(material.getStatus());
        checkBaseUnitUnchanged(material, oldUnit);
        checkGroupActive(material, material.getStatus());
        units.check(material, conversions);
        saveConversions(id, conversions);
        suppliers.replace(id, material.getMaterialType(), request.supplierIds());
        try {
            if (mapper.updateById(material) == 0) {
                // 读取之后、保存之前又被别人改了
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.material.codeDuplicated", request.code());
        }
        MaterialView after = view(mapper.selectById(id));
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
        // 草稿产品可能已经被草稿工艺流程用了（流程所属产品或支线的产出物料）
        boolean usedByRoute = jdbc.sql("""
                        select exists (select 1 from masterdata.route r where not r.deleted and (r.product_id = :id
                            or exists (select 1 from masterdata.route_branch b where b.route_id = r.id
                                       and b.output_material_id = :id)))""")
                .param("id", id).query(Boolean.class).single();
        if (usedByRoute) {
            throw BusinessException.conflict("masterdata.material.usedByRoute", material.getCode());
        }
        // 草稿物料可能已经被草稿 BOM 用了（产品、子项或替代料）
        boolean usedByBom = jdbc.sql("""
                        select exists (select 1 from masterdata.bom b where not b.deleted and (b.material_id = :id
                            or exists (select 1 from masterdata.bom_item i where i.bom_id = b.id and i.material_id = :id)
                            or exists (select 1 from masterdata.bom_alternate a where a.bom_id = b.id
                                       and a.material_id = :id)))""")
                .param("id", id).query(Boolean.class).single();
        if (usedByBom) {
            throw BusinessException.conflict("masterdata.material.usedByBom", material.getCode());
        }
        // 草稿物料可能已经被工艺标准、配方用了（产品，或匀浆配方里的物料）
        boolean usedByProcess = jdbc.sql("""
                        select exists (select 1 from masterdata.process_standard where material_id = :id and not deleted)
                            or exists (select 1 from masterdata.recipe r where not r.deleted and (r.material_id = :id
                                or exists (select 1 from masterdata.recipe_material m where m.recipe_id = r.id
                                           and m.material_id = :id)))""")
                .param("id", id).query(Boolean.class).single();
        if (usedByProcess) {
            throw BusinessException.conflict("masterdata.material.usedByProcess", material.getCode());
        }
        mapper.deleteById(material);
        MaterialView before = view(material);
        conversionMapper.delete(Wrappers.<MaterialUom>lambdaQuery().eq(MaterialUom::getMaterialId, id));
        suppliers.removeAll(id);
        audit.record(ENTITY, id, AuditLog.DELETE, material.getCode(), Map.of("before", before));
    }

    /** 批量启用（单条也走这里）。草稿和停用的都可以启用，已经启用的跳过。有一条没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        Completeness.Batch batch = Completeness.batch();
        for (Long id : ids.stream().distinct().toList()) {
            Material material = load(id);
            batch.add(material.getCode(), completeness(material));
        }
        batch.orThrow();
        // 启用的物料用到的物料组、单位都必须是启用的
        for (Long id : ids.stream().distinct().toList()) {
            Material material = load(id);
            checkGroupActive(material, DataStatus.ACTIVE);
            units.checkActive(material, currentConversions(id).keySet());
        }
        changeStatus(ids, DataStatus::activate);
    }

    /** 启用前必填的字段（2026-11-17 决策）：草稿可以先空着，启用时必须填全。 */
    static Completeness completeness(Material m) {
        return Completeness.check()
                .require("name", "masterdata.material.field.name", m.getName())
                .require("group", "masterdata.material.field.group", m.getGroupId())
                .require("unit", "masterdata.material.field.unit", m.getUnit());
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
     * 导入时按编码新增或更新。调用前所有行的格式都已经校验通过。
     * 新增的物料按 {@code activate} 决定是草稿还是直接启用；已有的物料只更新字段，不改状态。
     * 结果不是草稿的（直接启用的新物料、已经启用过的物料）必须填全，有一行没填完整批都不导入。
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
        List<Material> materials = new java.util.ArrayList<>();
        Completeness.Batch batch = Completeness.batch();
        for (CreateMaterial row : rows) {
            Material material = existing.get(row.code());
            String oldUnit = material == null ? null : material.getUnit();
            MaterialType oldType = material == null ? null : material.getMaterialType();
            if (material == null) {
                material = new Material();
                material.setCode(row.code());
                material.setStatus(DataStatus.initial(activate));
            }
            apply(material, row.name(), row.spec(), row.revision(), row.unit(), row.remark(),
                    material.getId() == null ? null : material.getExt());
            applyGroup(material, row.groupId(), oldType);
            if (material.getId() != null) {
                checkBaseUnitUnchanged(material, oldUnit);
            }
            checkGroupActive(material, material.getStatus());
            if (material.getStatus() != DataStatus.DRAFT) {
                batch.add(material.getCode(), completeness(material));
            }
            materials.add(material);
        }
        batch.orThrow();
        for (Material material : materials) {
            // 导入不改默认单位和物料换算，只检查基本单位
            units.check(material, material.getId() == null ? Map.of() : currentConversions(material.getId()));
        }
        for (Material material : materials) {
            boolean isNew = material.getId() == null;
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
                        m.getMaterialType() == null ? null : m.getMaterialType().name(), m.getUnit(), m.getStatus()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MaterialInfo> findById(long id) {
        return Optional.ofNullable(mapper.selectById(id))
                .map(m -> new MaterialInfo(m.getId(), m.getCode(), m.getName(), m.getSpec(),
                        m.getMaterialType() == null ? null : m.getMaterialType().name(), m.getUnit(), m.getStatus()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<MaterialInfo> searchActive(String keyword, String type, int limit) {
        String kw = StringUtils.hasText(keyword) ? keyword.strip() : null;
        MaterialType materialType = StringUtils.hasText(type) ? MaterialType.valueOf(type) : null;
        return mapper.selectPage(Page.of(1, Math.max(1, Math.min(limit, 200)), false), Wrappers.<Material>lambdaQuery()
                        .and(kw != null, w -> w.like(Material::getCode, kw).or().like(Material::getName, kw))
                        .eq(materialType != null, Material::getMaterialType, materialType)
                        .eq(Material::getStatus, DataStatus.ACTIVE)
                        .orderByAsc(Material::getCode))
                .getRecords().stream()
                .map(m -> new MaterialInfo(m.getId(), m.getCode(), m.getName(), m.getSpec(),
                        m.getMaterialType() == null ? null : m.getMaterialType().name(), m.getUnit(), m.getStatus()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> convertibleUnits(String materialCode) {
        Material m = byCode(materialCode);
        return units.convertibleUnits(m.getUnit(), currentConversions(m.getId()).keySet());
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal toBaseQuantity(String materialCode, BigDecimal quantity, String unit) {
        Material m = byCode(materialCode);
        return units.toBase(materialCode, m.getUnit(), currentConversions(m.getId()), quantity, unit);
    }

    private Material byCode(String code) {
        Material m = mapper.selectOne(Wrappers.<Material>lambdaQuery().eq(Material::getCode, code));
        if (m == null) {
            throw BusinessException.notFound("masterdata.material.codeNotFound", code);
        }
        return m;
    }

    // ---------- 单位 ----------

    /**
     * 基本单位只有草稿能改：启用后库存、投料、追溯里已经有按它记录的数量，改了单位，历史数量的含义就变了。
     */
    private static void checkBaseUnitUnchanged(Material m, String oldUnit) {
        if (m.getStatus() != DataStatus.DRAFT && oldUnit != null && !oldUnit.equals(m.getUnit())) {
            throw new BusinessException("masterdata.material.baseUnitLocked", m.getCode(), oldUnit);
        }
    }

    /** 默认单位和基本单位一样时存空（表示"用基本单位"），基本单位改了也不会留下过时的值。 */
    private static void applyDefaultUnits(Material m, String stockUnit, String bomUnit) {
        m.setStockUnit(StringUtils.hasText(stockUnit) && !stockUnit.equals(m.getUnit()) ? stockUnit : null);
        m.setBomUnit(StringUtils.hasText(bomUnit) && !bomUnit.equals(m.getUnit()) ? bomUnit : null);
    }

    private static Map<String, BigDecimal> conversionMap(List<Conversion> rows) {
        Map<String, BigDecimal> result = new java.util.LinkedHashMap<>();
        if (rows != null) {
            for (Conversion row : rows) {
                if (result.put(row.unit(), row.factor()) != null) {
                    throw new BusinessException("masterdata.material.conversionDuplicated", row.unit());
                }
            }
        }
        return result;
    }

    private Map<String, BigDecimal> currentConversions(long materialId) {
        Map<String, BigDecimal> result = new java.util.LinkedHashMap<>();
        conversionMapper.selectList(Wrappers.<MaterialUom>lambdaQuery().eq(MaterialUom::getMaterialId, materialId)
                        .orderByAsc(MaterialUom::getUomCode))
                .forEach(c -> result.put(c.getUomCode(), c.getFactor()));
        return result;
    }

    /** 物料换算整体替换：先删再插（换算记录没有自己的版本号，随物料的版本号一起防并发）。 */
    private void saveConversions(long materialId, Map<String, BigDecimal> conversions) {
        conversionMapper.delete(Wrappers.<MaterialUom>lambdaQuery().eq(MaterialUom::getMaterialId, materialId));
        conversions.forEach((unit, factor) -> {
            MaterialUom row = new MaterialUom();
            row.setMaterialId(materialId);
            row.setUomCode(unit);
            row.setFactor(factor);
            conversionMapper.insert(row);
        });
    }

    private Map<Long, List<Conversion>> conversionsOf(List<Material> materials) {
        Map<Long, List<Conversion>> result = new HashMap<>();
        List<Long> ids = materials.stream().map(Material::getId).toList();
        if (ids.isEmpty()) {
            return result;
        }
        conversionMapper.selectList(Wrappers.<MaterialUom>lambdaQuery().in(MaterialUom::getMaterialId, ids)
                        .orderByAsc(MaterialUom::getUomCode))
                .forEach(c -> result.computeIfAbsent(c.getMaterialId(), k -> new java.util.ArrayList<>())
                        .add(new Conversion(c.getUomCode(), c.getFactor().stripTrailingZeros())));
        return result;
    }

    private MaterialView view(Material m) {
        return MaterialView.of(m, groupsOf(List.of(m)).get(m.getGroupId()),
                conversionsOf(List.of(m)).getOrDefault(m.getId(), List.of()),
                suppliers.of(List.of(m.getId())).getOrDefault(m.getId(), List.of()));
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

    /**
     * 选物料组，物料类型由它的顶层组带出。启用过的物料不能换到别的物料类型（例如从物料变成成品）：
     * 产品定义、库存和单据都按类型处理过了。
     */
    private void applyGroup(Material m, Long groupId, MaterialType oldType) {
        if (groupId == null) {
            m.setGroupId(null);
            m.setMaterialType(null);
        } else {
            MaterialGroups.GroupRef group = groups.find(groupId)
                    .orElseThrow(() -> new BusinessException("masterdata.material.groupNotFound", groupId));
            m.setGroupId(groupId);
            m.setMaterialType(group.type());
        }
        if (m.getStatus() != DataStatus.DRAFT && oldType != null && oldType != m.getMaterialType()) {
            throw new BusinessException("masterdata.material.typeLocked", m.getCode());
        }
    }

    /** 物料不是草稿时（status 是保存或启用后的状态），物料组必须是启用的。 */
    private void checkGroupActive(Material m, DataStatus status) {
        if (status == DataStatus.DRAFT || m.getGroupId() == null) {
            return;
        }
        MaterialGroups.GroupRef group = groups.find(m.getGroupId())
                .orElseThrow(() -> new BusinessException("masterdata.material.groupNotFound", m.getGroupId()));
        if (group.status() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.material.groupNotActive", group.code());
        }
        if (group.type() == null) {
            throw new BusinessException("masterdata.material.groupWithoutType", group.code());
        }
    }

    private Map<Long, MaterialGroups.GroupRef> groupsOf(List<Material> materials) {
        return groups.names(materials.stream().map(Material::getGroupId).filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet()));
    }

    private static void apply(Material material, String name, String spec, String revision, String unit,
                              String remark, Map<String, Object> ext) {
        material.setName(StringUtils.hasText(name) ? name.strip() : null);
        material.setSpec(StringUtils.hasText(spec) ? spec.strip() : null);
        material.setRevision(StringUtils.hasText(revision) ? revision.strip() : null);
        material.setUnit(StringUtils.hasText(unit) ? unit.strip() : null);
        material.setRemark(StringUtils.hasText(remark) ? remark.strip() : null);
        material.setExt(ext == null ? Map.of() : ext);
    }

    private LambdaQueryWrapper<Material> where(MaterialSearch search) {
        String keyword = StringUtils.hasText(search.keyword()) ? search.keyword().strip() : null;
        return Wrappers.<Material>lambdaQuery()
                .and(keyword != null, w -> w.like(Material::getCode, keyword).or().like(Material::getName, keyword))
                .eq(search.type() != null, Material::getMaterialType, search.type())
                .in(search.types() != null && !search.types().isEmpty(), Material::getMaterialType, search.types())
                .in(search.groupId() != null, Material::getGroupId,
                        search.groupId() == null ? List.of() : groups.subtree(search.groupId()))
                .eq(search.status() != null, Material::getStatus, search.status());
    }
}
