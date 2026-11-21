package com.wisdytech.mes.platform.org;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import com.wisdytech.mes.platform.org.OrgUnitDtos.CreateOrgUnit;
import com.wisdytech.mes.platform.org.OrgUnitDtos.OrgUnitView;
import com.wisdytech.mes.platform.org.OrgUnitDtos.UpdateOrgUnit;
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
 * 组织架构的业务规则。树形数据比物料多几条规则：
 * <ol>
 *     <li>上级必须存在；</li>
 *     <li>不能把组织移到它自己或它的下级下面（否则树会变成一个圈）；</li>
 *     <li>还有下级的组织不能删除，要先删下级或把下级移走；</li>
 *     <li>数据状态和上下级一致：上级不是启用状态时，下级不能启用（也不能把启用的组织移到它下面）；
 *     还有启用的下级时，上级不能停用。</li>
 * </ol>
 * 只有草稿能删除，而用户只能选启用的组织，所以删除组织时不会出现"下面还有用户"的情况。
 */
@Service
class OrgUnitService {

    static final String ENTITY = "platform.org_unit";

    private final OrgUnitMapper mapper;
    private final AuditLog audit;
    private final JdbcClient jdbc;

    OrgUnitService(OrgUnitMapper mapper, AuditLog audit, JdbcClient jdbc) {
        this.mapper = mapper;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    List<OrgUnitView> list() {
        return mapper.selectList(Wrappers.<OrgUnit>lambdaQuery()
                        .orderByAsc(OrgUnit::getSortOrder).orderByAsc(OrgUnit::getCode))
                .stream().map(OrgUnitView::of).toList();
    }

    @Transactional(readOnly = true)
    OrgUnitView get(long id) {
        return OrgUnitView.of(load(id));
    }

    @Transactional
    OrgUnitView create(CreateOrgUnit request) {
        lockTree();
        if (existsByCode(request.code())) {
            throw BusinessException.conflict("platform.org.codeDuplicated", request.code());
        }
        OrgUnit parent = loadParent(request.parentId());
        DataStatus status = DataStatus.initial(request.activate());
        checkParentAllows(parent, status);
        OrgUnit org = new OrgUnit();
        org.setCode(request.code());
        org.setParentId(request.parentId());
        org.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        org.setStatus(status);
        apply(org, request.name(), request.remark(), request.ext());
        completeness(org).requireIfNotDraft(status);
        try {
            mapper.insert(org);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("platform.org.codeDuplicated", request.code());
        }
        OrgUnitView created = OrgUnitView.of(mapper.selectById(org.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    OrgUnitView update(long id, UpdateOrgUnit request) {
        lockTree();
        OrgUnit org = load(id);
        if (!org.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        OrgUnitView before = OrgUnitView.of(org);
        if (!org.getCode().equals(request.code())) {
            org.getStatus().checkCodeChangeable();
            if (existsByCode(request.code())) {
                throw BusinessException.conflict("platform.org.codeDuplicated", request.code());
            }
            org.setCode(request.code());
        }
        if (!Objects.equals(org.getParentId(), request.parentId())) {
            OrgUnit parent = loadParent(request.parentId());
            checkNoCycle(id, request.parentId());
            checkParentAllows(parent, org.getStatus());
        }
        org.setParentId(request.parentId());
        org.setSortOrder(request.sortOrder());
        apply(org, request.name(), request.remark(), request.ext());
        completeness(org).requireIfNotDraft(org.getStatus());
        try {
            if (mapper.updateById(org) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("platform.org.codeDuplicated", request.code());
        }
        OrgUnitView after = OrgUnitView.of(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        lockTree();
        OrgUnit org = load(id);
        org.getStatus().checkDeletable();
        if (mapper.exists(Wrappers.<OrgUnit>lambdaQuery().eq(OrgUnit::getParentId, id))) {
            throw BusinessException.conflict("platform.org.hasChildren", org.getCode());
        }
        mapper.deleteById(org);
        audit.record(ENTITY, id, AuditLog.DELETE, org.getCode(), Map.of("before", OrgUnitView.of(org)));
    }

    /** 批量启用。同一批里同时有上级和下级时，先启用上级。 */
    @Transactional
    void activate(List<Long> ids) {
        lockTree();
        Map<Long, OrgUnit> all = loadAll();
        List<OrgUnit> targets = targets(ids, all);
        targets.sort(Comparator.comparingInt(o -> depth(o, all)));
        Completeness.Batch batch = Completeness.batch();
        targets.forEach(o -> batch.add(o.getCode(), completeness(o)));
        batch.orThrow();
        for (OrgUnit org : targets) {
            if (org.getStatus() == DataStatus.ACTIVE) {
                continue;
            }
            checkParentAllows(org.getParentId() == null ? null : all.get(org.getParentId()), DataStatus.ACTIVE);
            changeStatus(org, DataStatus.ACTIVE);
        }
    }

    /** 批量停用。同一批里同时有上级和下级时，先停用下级。 */
    @Transactional
    void deactivate(List<Long> ids) {
        lockTree();
        Map<Long, OrgUnit> all = loadAll();
        List<OrgUnit> targets = targets(ids, all);
        targets.sort(Comparator.comparingInt((OrgUnit o) -> depth(o, all)).reversed());
        for (OrgUnit org : targets) {
            if (org.getStatus() == DataStatus.INACTIVE) {
                continue;
            }
            DataStatus next = org.getStatus().deactivate();
            boolean hasActiveChild = all.values().stream()
                    .anyMatch(o -> Objects.equals(o.getParentId(), org.getId()) && o.getStatus() == DataStatus.ACTIVE);
            if (hasActiveChild) {
                throw BusinessException.conflict("platform.org.hasActiveChildren", org.getCode());
            }
            changeStatus(org, next);
        }
    }

    /** 启用前必填的字段（2026-11-17 决策）：草稿可以先空着，启用时必须填全。 */
    static Completeness completeness(OrgUnit o) {
        return Completeness.check().require("name", "platform.org.field.name", o.getName());
    }

    private void changeStatus(OrgUnit org, DataStatus next) {
        DataStatus before = org.getStatus();
        org.setStatus(next);
        if (mapper.updateById(org) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, org.getId(), AuditLog.UPDATE, org.getCode(),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    /**
     * 改树结构的操作排队执行。否则两个人同时把 A 移到 B 下面、把 B 移到 A 下面，各自检查都通过，树就成了一个圈。
     * 锁在事务结束时自动释放；组织架构很少修改，排队不影响使用。
     */
    private void lockTree() {
        jdbc.sql("select pg_advisory_xact_lock(hashtext('platform.org_unit'))").query().singleValue();
    }

    private OrgUnit loadParent(Long parentId) {
        if (parentId == null) {
            return null;
        }
        OrgUnit parent = mapper.selectById(parentId);
        if (parent == null) {
            throw new BusinessException("platform.org.parentNotFound", parentId);
        }
        return parent;
    }

    /** 启用的组织只能挂在启用的上级下面；草稿和停用的组织挂在哪里都可以。 */
    private static void checkParentAllows(OrgUnit parent, DataStatus childStatus) {
        if (parent != null && childStatus == DataStatus.ACTIVE && parent.getStatus() != DataStatus.ACTIVE) {
            throw new BusinessException("platform.org.parentNotActive", parent.getCode());
        }
    }

    /** 从新上级一路往上找，只要碰到自己，就说明新上级是自己或自己的下级。 */
    private void checkNoCycle(long id, Long newParentId) {
        Map<Long, Long> parentOf = new HashMap<>();
        for (OrgUnit o : mapper.selectList(Wrappers.<OrgUnit>lambdaQuery().select(OrgUnit::getId, OrgUnit::getParentId))) {
            parentOf.put(o.getId(), o.getParentId());
        }
        for (Long current = newParentId; current != null; current = parentOf.get(current)) {
            if (current == id) {
                throw new BusinessException("platform.org.parentCycle");
            }
        }
    }

    private Map<Long, OrgUnit> loadAll() {
        Map<Long, OrgUnit> all = new HashMap<>();
        mapper.selectList(Wrappers.lambdaQuery()).forEach(o -> all.put(o.getId(), o));
        return all;
    }

    private static List<OrgUnit> targets(List<Long> ids, Map<Long, OrgUnit> all) {
        return new ArrayList<>(ids.stream().distinct().map(id -> {
            OrgUnit org = all.get(id);
            if (org == null) {
                throw BusinessException.notFound("platform.org.notFound", id);
            }
            return org;
        }).toList());
    }

    private static int depth(OrgUnit org, Map<Long, OrgUnit> all) {
        int depth = 0;
        for (Long p = org.getParentId(); p != null && all.containsKey(p) && depth < 1000; p = all.get(p).getParentId()) {
            depth++;
        }
        return depth;
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<OrgUnit>lambdaQuery().eq(OrgUnit::getCode, code));
    }

    private OrgUnit load(long id) {
        OrgUnit org = mapper.selectById(id);
        if (org == null) {
            throw BusinessException.notFound("platform.org.notFound", id);
        }
        return org;
    }

    private static void apply(OrgUnit org, String name, String remark, Map<String, Object> ext) {
        org.setName(StringUtils.hasText(name) ? name.strip() : null);
        org.setRemark(StringUtils.hasText(remark) ? remark.strip() : null);
        org.setExt(ext == null ? Map.of() : ext);
    }
}
