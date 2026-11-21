package com.wisdytech.mes.masterdata.materialgroup;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.masterdata.material.MaterialType;
import com.wisdytech.mes.masterdata.materialgroup.MaterialGroupDtos.CreateMaterialGroup;
import com.wisdytech.mes.masterdata.materialgroup.MaterialGroupDtos.MaterialGroupView;
import com.wisdytech.mes.masterdata.materialgroup.MaterialGroupDtos.UpdateMaterialGroup;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 物料组的业务规则（2026-11-17 决策）。树形主数据照组织架构写，另外有这些规则：
 * <ol>
 *   <li>只有顶层组选物料类型，子组继承（子组填了也不保存）；</li>
 *   <li>编码、上级、物料类型只有草稿能改：启用后物料已经按它带出了物料类型；
 *   草稿组移动或改类型时，用到它（和它下级）的物料跟着改物料类型（这些物料一定也是草稿）；</li>
 *   <li>上级启用了才能启用；还有启用的下级、或者还有启用的物料在用时不能停用；</li>
 *   <li>还有下级、或者还有物料在用时不能删除。</li>
 * </ol>
 */
@Service
class MaterialGroupService {

    static final String ENTITY = "masterdata.material_group";

    private final MaterialGroupMapper mapper;
    private final AuditLog audit;
    private final JdbcClient jdbc;

    MaterialGroupService(MaterialGroupMapper mapper, AuditLog audit, JdbcClient jdbc) {
        this.mapper = mapper;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    List<MaterialGroupView> list() {
        Map<Long, MaterialGroup> all = loadAll();
        return all.values().stream()
                .sorted(Comparator.comparing(MaterialGroup::getSortOrder).thenComparing(MaterialGroup::getCode))
                .map(g -> view(g, all)).toList();
    }

    @Transactional(readOnly = true)
    MaterialGroupView get(long id) {
        return view(load(id), loadAll());
    }

    @Transactional
    MaterialGroupView create(CreateMaterialGroup request) {
        lockTree();
        if (existsByCode(request.code())) {
            throw BusinessException.conflict("masterdata.materialGroup.codeDuplicated", request.code());
        }
        MaterialGroup parent = loadParent(request.parentId());
        MaterialGroup group = new MaterialGroup();
        group.setCode(request.code());
        group.setParentId(request.parentId());
        group.setMaterialType(parent == null ? request.materialType() : null);
        group.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        group.setStatus(DataStatus.initial(request.activate()));
        apply(group, request.name(), request.remark(), request.ext());
        completeness(group).requireIfNotDraft(group.getStatus());
        checkParentAllows(parent, group.getStatus());
        try {
            mapper.insert(group);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.materialGroup.codeDuplicated", request.code());
        }
        MaterialGroupView created = get(group.getId());
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    MaterialGroupView update(long id, UpdateMaterialGroup request) {
        lockTree();
        MaterialGroup group = load(id);
        if (!group.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        MaterialGroupView before = get(id);
        if (!group.getCode().equals(request.code())) {
            group.getStatus().checkCodeChangeable();
            if (existsByCode(request.code())) {
                throw BusinessException.conflict("masterdata.materialGroup.codeDuplicated", request.code());
            }
            group.setCode(request.code());
        }
        MaterialType type = request.parentId() == null ? request.materialType() : null;
        boolean structureChanged = !Objects.equals(group.getParentId(), request.parentId())
                || group.getMaterialType() != type;
        if (structureChanged) {
            if (group.getStatus() != DataStatus.DRAFT) {
                throw new BusinessException("masterdata.materialGroup.structureLocked");
            }
            MaterialGroup parent = loadParent(request.parentId());
            checkNoCycle(id, request.parentId());
            checkParentAllows(parent, group.getStatus());
            group.setParentId(request.parentId());
            group.setMaterialType(type);
        }
        group.setSortOrder(request.sortOrder());
        apply(group, request.name(), request.remark(), request.ext());
        completeness(group).requireIfNotDraft(group.getStatus());
        try {
            if (mapper.updateById(group) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.materialGroup.codeDuplicated", request.code());
        }
        if (structureChanged) {
            syncMaterialTypes(id);
        }
        MaterialGroupView after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        lockTree();
        MaterialGroup group = load(id);
        group.getStatus().checkDeletable();
        if (mapper.exists(Wrappers.<MaterialGroup>lambdaQuery().eq(MaterialGroup::getParentId, id))) {
            throw BusinessException.conflict("masterdata.materialGroup.hasChildren", group.getCode());
        }
        if (usedByMaterials(id, false)) {
            throw BusinessException.conflict("masterdata.materialGroup.inUse", group.getCode());
        }
        MaterialGroupView before = get(id);
        mapper.deleteById(group);
        audit.record(ENTITY, id, AuditLog.DELETE, group.getCode(), Map.of("before", before));
    }

    /** 批量启用：先启用上级；有一个没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        lockTree();
        Map<Long, MaterialGroup> all = loadAll();
        List<MaterialGroup> targets = targets(ids, all);
        Completeness.Batch batch = Completeness.batch();
        targets.forEach(g -> batch.add(g.getCode(), completeness(g)));
        batch.orThrow();
        targets.sort(Comparator.comparingInt(g -> depth(g, all)));
        for (MaterialGroup group : targets) {
            if (group.getStatus() != DataStatus.ACTIVE) {
                checkParentAllows(all.get(group.getParentId()), DataStatus.ACTIVE);
                changeStatus(group, DataStatus.ACTIVE);
            }
        }
    }

    /** 批量停用：先停用下级；还有启用的下级或启用的物料在用时不能停用。 */
    @Transactional
    void deactivate(List<Long> ids) {
        lockTree();
        Map<Long, MaterialGroup> all = loadAll();
        List<MaterialGroup> targets = targets(ids, all);
        targets.sort(Comparator.comparingInt((MaterialGroup g) -> depth(g, all)).reversed());
        for (MaterialGroup group : targets) {
            if (group.getStatus() == DataStatus.INACTIVE) {
                continue;
            }
            DataStatus next = group.getStatus().deactivate();
            boolean activeChild = all.values().stream().anyMatch(g ->
                    Objects.equals(g.getParentId(), group.getId()) && g.getStatus() == DataStatus.ACTIVE);
            if (activeChild || usedByMaterials(group.getId(), true)) {
                throw BusinessException.conflict("masterdata.materialGroup.hasActiveUsers", group.getCode());
            }
            changeStatus(group, next);
        }
    }

    /** 启用前必填：名称；顶层组还要选物料类型。 */
    static Completeness completeness(MaterialGroup g) {
        Completeness check = Completeness.check().require("name", "masterdata.materialGroup.field.name", g.getName());
        if (g.getParentId() == null) {
            check.require("materialType", "masterdata.materialGroup.field.materialType", g.getMaterialType());
        }
        return check;
    }

    // ---------- 内部 ----------

    /** 草稿组移动或改类型后，用到它和它下级的物料跟着改物料类型。 */
    private void syncMaterialTypes(long id) {
        Map<Long, MaterialGroup> all = loadAll();
        List<Long> subtree = new ArrayList<>(List.of(id));
        for (int i = 0; i < subtree.size(); i++) {
            long current = subtree.get(i);
            all.values().stream().filter(g -> Objects.equals(g.getParentId(), current)).forEach(g -> subtree.add(g.getId()));
        }
        MaterialType type = effectiveType(all.get(id), all);
        jdbc.sql("update masterdata.material set material_type = :type where group_id in (:ids)")
                .param("type", type == null ? null : type.name()).param("ids", subtree).update();
    }

    private boolean usedByMaterials(long groupId, boolean onlyActive) {
        return jdbc.sql("select exists (select 1 from masterdata.material where group_id = :id and not deleted"
                        + (onlyActive ? " and status = 'ACTIVE')" : ")"))
                .param("id", groupId).query(Boolean.class).single();
    }

    private void lockTree() {
        jdbc.sql("select pg_advisory_xact_lock(hashtext('masterdata.material_group'))").query().singleValue();
    }

    private MaterialGroup loadParent(Long parentId) {
        if (parentId == null) {
            return null;
        }
        MaterialGroup parent = mapper.selectById(parentId);
        if (parent == null) {
            throw new BusinessException("masterdata.materialGroup.parentNotFound", parentId);
        }
        return parent;
    }

    private static void checkParentAllows(MaterialGroup parent, DataStatus status) {
        if (parent != null && status == DataStatus.ACTIVE && parent.getStatus() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.materialGroup.parentNotActive", parent.getCode());
        }
    }

    private void checkNoCycle(long id, Long newParentId) {
        Map<Long, MaterialGroup> all = loadAll();
        for (Long current = newParentId; current != null; current = all.get(current) == null ? null : all.get(current).getParentId()) {
            if (current == id) {
                throw new BusinessException("masterdata.materialGroup.parentCycle");
            }
        }
    }

    private void changeStatus(MaterialGroup group, DataStatus next) {
        DataStatus before = group.getStatus();
        group.setStatus(next);
        if (mapper.updateById(group) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, group.getId(), AuditLog.UPDATE, group.getCode(),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    private static MaterialType effectiveType(MaterialGroup group, Map<Long, MaterialGroup> all) {
        MaterialGroup current = group;
        for (int i = 0; current != null && current.getParentId() != null && i < 100; i++) {
            current = all.get(current.getParentId());
        }
        return current == null ? null : current.getMaterialType();
    }

    private static int depth(MaterialGroup group, Map<Long, MaterialGroup> all) {
        int depth = 0;
        for (Long p = group.getParentId(); p != null && all.containsKey(p) && depth < 100; p = all.get(p).getParentId()) {
            depth++;
        }
        return depth;
    }

    private Map<Long, MaterialGroup> loadAll() {
        Map<Long, MaterialGroup> all = new HashMap<>();
        mapper.selectList(Wrappers.lambdaQuery()).forEach(g -> all.put(g.getId(), g));
        return all;
    }

    private static List<MaterialGroup> targets(List<Long> ids, Map<Long, MaterialGroup> all) {
        return new ArrayList<>(ids.stream().distinct().map(id -> {
            MaterialGroup group = all.get(id);
            if (group == null) {
                throw BusinessException.notFound("masterdata.materialGroup.notFound", id);
            }
            return group;
        }).toList());
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<MaterialGroup>lambdaQuery().eq(MaterialGroup::getCode, code));
    }

    private MaterialGroup load(long id) {
        MaterialGroup group = mapper.selectById(id);
        if (group == null) {
            throw BusinessException.notFound("masterdata.materialGroup.notFound", id);
        }
        return group;
    }

    private static void apply(MaterialGroup group, String name, String remark, Map<String, Object> ext) {
        group.setName(StringUtils.hasText(name) ? name.strip() : null);
        group.setRemark(StringUtils.hasText(remark) ? remark.strip() : null);
        group.setExt(ext == null ? Map.of() : ext);
    }

    private static MaterialGroupView view(MaterialGroup g, Map<Long, MaterialGroup> all) {
        return new MaterialGroupView(g.getId(), g.getCode(), g.getName(), g.getParentId(), g.getMaterialType(),
                effectiveType(g, all), g.getSortOrder(), g.getStatus(), completeness(g).missingFields(),
                g.getRemark(), g.getExt(), g.getVersion(), g.getUpdatedBy(), g.getUpdatedAt());
    }
}
