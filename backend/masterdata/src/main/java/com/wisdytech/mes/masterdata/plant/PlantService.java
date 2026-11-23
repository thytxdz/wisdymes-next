package com.wisdytech.mes.masterdata.plant;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.masterdata.plant.PlantDtos.CreatePlantUnit;
import com.wisdytech.mes.masterdata.plant.PlantDtos.PlantUnitView;
import com.wisdytech.mes.masterdata.plant.PlantDtos.UpdatePlantUnit;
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
 * 工厂结构的业务规则（2026-11-17 决策）。树形主数据照组织架构写，另外有这些规则：
 * <ol>
 *     <li>层级固定：工段和车间的上级是厂区，产线的上级是工段，工位的上级是产线，厂区没有上级；</li>
 *     <li>工位所在的车间要和工位在同一个厂区；</li>
 *     <li>名称、产线类型、工位所在车间是"启用前必填"：草稿可以先空着（2026-11-17 决策）；</li>
 *     <li>编码、上级、所在车间只有草稿能改（启用后可能已经被生产记录用到）；</li>
 *     <li>数据状态和上下级一致：上级（工位还有所在车间）启用了，下级才能启用；
 *     还有启用的下级（车间还有启用的工位）时不能停用。所以停用的节点下面不会有启用的节点，
 *     "上级停用后下级不能再被引用"自然成立；</li>
 *     <li>还有下级（车间里还有工位）时不能删除；只有草稿能删除。</li>
 * </ol>
 */
@Service
class PlantService {

    static final String ENTITY = "masterdata.plant_unit";

    private final PlantUnitMapper mapper;
    private final AuditLog audit;
    private final JdbcClient jdbc;

    PlantService(PlantUnitMapper mapper, AuditLog audit, JdbcClient jdbc) {
        this.mapper = mapper;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    List<PlantUnitView> list() {
        return mapper.selectList(Wrappers.<PlantUnit>lambdaQuery()
                        .orderByAsc(PlantUnit::getSortOrder).orderByAsc(PlantUnit::getCode))
                .stream().map(PlantUnitView::of).toList();
    }

    @Transactional(readOnly = true)
    PlantUnitView get(long id) {
        return PlantUnitView.of(load(id));
    }

    @Transactional
    PlantUnitView create(CreatePlantUnit request) {
        lockTree();
        if (existsByCode(request.code())) {
            throw BusinessException.conflict("masterdata.plant.codeDuplicated", request.code());
        }
        PlantUnitKind kind = request.kind();
        DataStatus status = DataStatus.initial(request.activate());
        PlantUnit parent = checkParent(kind, request.parentId());
        PlantUnit workshop = checkWorkshop(kind, request.workshopId(), parent);
        PlantUnit unit = new PlantUnit();
        unit.setKind(kind);
        unit.setCode(request.code());
        unit.setParentId(request.parentId());
        unit.setWorkshopId(kind == PlantUnitKind.STATION ? request.workshopId() : null);
        unit.setOperationId(kind == PlantUnitKind.STATION ? request.operationId() : null);
        unit.setStatus(status);
        unit.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        apply(unit, request.name(), request.lineType(), request.address(), request.remark(), request.ext());
        // 先提示缺哪些必填项，再提示上级、车间有没有启用
        completeness(unit).requireIfNotDraft(status);
        checkCanBe(status, parent, workshop);
        checkOperation(unit, status);
        try {
            mapper.insert(unit);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.plant.codeDuplicated", request.code());
        }
        PlantUnitView created = PlantUnitView.of(mapper.selectById(unit.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    PlantUnitView update(long id, UpdatePlantUnit request) {
        lockTree();
        PlantUnit unit = load(id);
        if (!unit.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        PlantUnitView before = PlantUnitView.of(unit);
        PlantUnitKind kind = unit.getKind();
        Long workshopId = kind == PlantUnitKind.STATION ? request.workshopId() : null;
        if (!unit.getCode().equals(request.code())) {
            unit.getStatus().checkCodeChangeable();
            if (existsByCode(request.code())) {
                throw BusinessException.conflict("masterdata.plant.codeDuplicated", request.code());
            }
            unit.setCode(request.code());
        }
        boolean moved = !Objects.equals(unit.getParentId(), request.parentId())
                || !Objects.equals(unit.getWorkshopId(), workshopId);
        if (moved) {
            if (unit.getStatus() != DataStatus.DRAFT) {
                throw new BusinessException("masterdata.plant.structureLocked");
            }
            PlantUnit parent = checkParent(kind, request.parentId());
            checkWorkshop(kind, workshopId, parent);
            checkStationsStayInSite(unit, parent);
            unit.setParentId(request.parentId());
            unit.setWorkshopId(workshopId);
        }
        unit.setSortOrder(request.sortOrder());
        Long operationId = kind == PlantUnitKind.STATION ? request.operationId() : null;
        // 工位换了工序：挂在上面的设备可能做不了新工序，要先从设备上卸下来
        if (!Objects.equals(unit.getOperationId(), operationId) && equipmentOn(id)) {
            throw BusinessException.conflict("masterdata.plant.stationHasEquipment", unit.getCode());
        }
        unit.setOperationId(operationId);
        apply(unit, request.name(), request.lineType(), request.address(), request.remark(), request.ext());
        completeness(unit).requireIfNotDraft(unit.getStatus());
        checkOperation(unit, unit.getStatus());
        try {
            if (mapper.updateById(unit) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.plant.codeDuplicated", request.code());
        }
        PlantUnitView after = PlantUnitView.of(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        lockTree();
        PlantUnit unit = load(id);
        unit.getStatus().checkDeletable();
        if (mapper.exists(Wrappers.<PlantUnit>lambdaQuery().eq(PlantUnit::getParentId, id))) {
            throw BusinessException.conflict("masterdata.plant.hasChildren", unit.getCode());
        }
        if (mapper.exists(Wrappers.<PlantUnit>lambdaQuery().eq(PlantUnit::getWorkshopId, id))) {
            throw BusinessException.conflict("masterdata.plant.workshopHasStations", unit.getCode());
        }
        if (operationsInArea(id, false)) {
            throw BusinessException.conflict("masterdata.plant.areaHasOperations", unit.getCode());
        }
        boolean inRoute = unit.getKind() == PlantUnitKind.LINE && jdbc.sql("""
                        select exists (select 1 from masterdata.route_line l join masterdata.route r on r.id = l.route_id
                                       where l.line_id = :id and not r.deleted)""")
                .param("id", id).query(Boolean.class).single();
        if (inRoute) {
            throw BusinessException.conflict("masterdata.plant.lineInRoute", unit.getCode());
        }
        boolean usedByEquipment = equipmentOn(id) || jdbc.sql("""
                        select exists (select 1 from masterdata.equipment where workshop_id = :id and not deleted)""")
                .param("id", id).query(Boolean.class).single();
        if (usedByEquipment) {
            throw BusinessException.conflict("masterdata.plant.usedByEquipment", unit.getCode());
        }
        mapper.deleteById(unit);
        audit.record(ENTITY, id, AuditLog.DELETE, unit.getCode(), Map.of("before", PlantUnitView.of(unit)));
    }

    /** 有设备挂在这个工位上 */
    private boolean equipmentOn(long stationId) {
        return jdbc.sql("""
                        select exists (select 1 from masterdata.equipment_station es
                                       join masterdata.equipment e on e.id = es.equipment_id
                                       where es.station_id = :id and not e.deleted)""")
                .param("id", stationId).query(Boolean.class).single();
    }

    /** 批量启用。同一批里有上级和下级（或车间和它的工位）时，先启用上级和车间。 */
    @Transactional
    void activate(List<Long> ids) {
        lockTree();
        Map<Long, PlantUnit> all = loadAll();
        List<PlantUnit> targets = targets(ids, all);
        targets.sort(Comparator.comparingInt(u -> u.getKind().depth()));
        Completeness.Batch batch = Completeness.batch();
        targets.forEach(u -> batch.add(u.getCode(), completeness(u)));
        batch.orThrow();
        for (PlantUnit unit : targets) {
            if (unit.getStatus() == DataStatus.ACTIVE) {
                continue;
            }
            checkCanBe(DataStatus.ACTIVE, all.get(unit.getParentId()), all.get(unit.getWorkshopId()));
            checkOperation(unit, DataStatus.ACTIVE);
            changeStatus(unit, DataStatus.ACTIVE);
        }
    }

    /** 批量停用。同一批里有上级和下级时，先停用下级。 */
    @Transactional
    void deactivate(List<Long> ids) {
        lockTree();
        Map<Long, PlantUnit> all = loadAll();
        List<PlantUnit> targets = targets(ids, all);
        targets.sort(Comparator.comparingInt((PlantUnit u) -> u.getKind().depth()).reversed());
        for (PlantUnit unit : targets) {
            if (unit.getStatus() == DataStatus.INACTIVE) {
                continue;
            }
            DataStatus next = unit.getStatus().deactivate();
            boolean hasActiveChild = all.values().stream().anyMatch(u -> u.getStatus() == DataStatus.ACTIVE
                    && (Objects.equals(u.getParentId(), unit.getId()) || Objects.equals(u.getWorkshopId(), unit.getId())));
            if (hasActiveChild) {
                throw BusinessException.conflict("masterdata.plant.hasActiveChildren", unit.getCode());
            }
            if (unit.getKind() == PlantUnitKind.AREA && operationsInArea(unit.getId(), true)) {
                throw BusinessException.conflict("masterdata.plant.areaHasActiveOperations", unit.getCode());
            }
            changeStatus(unit, next);
        }
    }

    /** 启用前必填的字段（2026-11-17 决策）：草稿可以先空着，启用时必须填全。 */
    static Completeness completeness(PlantUnit u) {
        Completeness check = Completeness.check().require("name", "masterdata.plant.field.name", u.getName());
        if (u.getKind() == PlantUnitKind.LINE) {
            check.require("lineType", "masterdata.plant.field.lineType", u.getLineType());
        }
        if (u.getKind() == PlantUnitKind.STATION) {
            check.require("workshopId", "masterdata.plant.field.workshop", u.getWorkshopId());
        }
        return check;
    }

    private void changeStatus(PlantUnit unit, DataStatus next) {
        DataStatus before = unit.getStatus();
        unit.setStatus(next);
        if (mapper.updateById(unit) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, unit.getId(), AuditLog.UPDATE, unit.getCode(),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    /** 改结构的操作排队执行，防止两个人同时改造成上下级对不上（做法同组织架构）。 */
    private void lockTree() {
        jdbc.sql("select pg_advisory_xact_lock(hashtext('masterdata.plant_unit'))").query().singleValue();
    }

    /** 上级必须存在，而且是这种节点该有的上级（例如产线的上级必须是工段）。 */
    private PlantUnit checkParent(PlantUnitKind kind, Long parentId) {
        if (kind.parentKind() == null) {
            if (parentId != null) {
                throw new BusinessException("masterdata.plant.siteHasNoParent");
            }
            return null;
        }
        if (parentId == null) {
            throw new BusinessException("masterdata.plant.parentRequired." + kind.name());
        }
        PlantUnit parent = mapper.selectById(parentId);
        if (parent == null) {
            throw new BusinessException("masterdata.plant.parentNotFound", parentId);
        }
        if (parent.getKind() != kind.parentKind()) {
            throw new BusinessException("masterdata.plant.parentRequired." + kind.name());
        }
        return parent;
    }

    /** 工位的车间要和工位在同一个厂区（车间是启用前必填，草稿可以先不选）。其他节点不用车间。 */
    private PlantUnit checkWorkshop(PlantUnitKind kind, Long workshopId, PlantUnit line) {
        if (kind != PlantUnitKind.STATION) {
            return null;
        }
        if (workshopId == null) {
            return null;
        }
        PlantUnit workshop = mapper.selectById(workshopId);
        if (workshop == null || workshop.getKind() != PlantUnitKind.WORKSHOP) {
            throw new BusinessException("masterdata.plant.workshopNotFound", workshopId);
        }
        if (!Objects.equals(siteOf(line), workshop.getParentId())) {
            throw new BusinessException("masterdata.plant.workshopOtherSite", workshop.getCode());
        }
        return workshop;
    }

    /**
     * 草稿的工段、产线、车间换到别的厂区时，下级跟着一起走。要保证工位和它所在的车间仍在同一个厂区：
     * 移动工段或产线时看它下面的工位，移动车间时看位于车间里的工位。
     */
    private void checkStationsStayInSite(PlantUnit moving, PlantUnit newParent) {
        if (moving.getKind() == PlantUnitKind.STATION || newParent == null) {
            return;
        }
        Long newSite = siteOf(newParent);
        Map<Long, PlantUnit> all = loadAll();
        if (moving.getKind() == PlantUnitKind.WORKSHOP) {
            for (PlantUnit station : all.values()) {
                if (Objects.equals(station.getWorkshopId(), moving.getId()) && !Objects.equals(siteOf(station, all), newSite)) {
                    throw new BusinessException("masterdata.plant.workshopOtherSite", moving.getCode());
                }
            }
            return;
        }
        for (PlantUnit station : descendants(moving.getId())) {
            PlantUnit workshop = all.get(station.getWorkshopId());
            if (workshop != null && !Objects.equals(workshop.getParentId(), newSite)) {
                throw new BusinessException("masterdata.plant.workshopOtherSite", workshop.getCode());
            }
        }
    }

    private static Long siteOf(PlantUnit unit, Map<Long, PlantUnit> all) {
        PlantUnit current = unit;
        for (int i = 0; current != null && current.getKind() != PlantUnitKind.SITE && i < 10; i++) {
            current = all.get(current.getParentId());
        }
        return current == null ? null : current.getId();
    }

    /** 启用的节点只能挂在启用的上级下面、位于启用的车间里；草稿和停用的挂在哪里都可以。 */
    private static void checkCanBe(DataStatus status, PlantUnit parent, PlantUnit workshop) {
        if (status != DataStatus.ACTIVE) {
            return;
        }
        if (parent != null && parent.getStatus() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.plant.parentNotActive", parent.getCode());
        }
        if (workshop != null && workshop.getStatus() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.plant.workshopNotActive", workshop.getCode());
        }
    }

    /** 工位的工序必须存在；启用的工位只能选启用的工序（2026-11-19 决策：一个工位只做一道工序）。 */
    private void checkOperation(PlantUnit unit, DataStatus status) {
        if (unit.getOperationId() == null) {
            return;
        }
        var operation = jdbc.sql("select code, status from masterdata.operation where id = :id and not deleted")
                .param("id", unit.getOperationId())
                .query((rs, i) -> new String[] {rs.getString(1), rs.getString(2)}).optional()
                .orElseThrow(() -> new BusinessException("masterdata.plant.operationNotFound", unit.getOperationId()));
        if (status == DataStatus.ACTIVE && !DataStatus.ACTIVE.name().equals(operation[1])) {
            throw new BusinessException("masterdata.plant.operationNotActive", operation[0]);
        }
    }

    /** 有没有工序挂在这个工段上；onlyActive 为真时只看启用的工序。 */
    private boolean operationsInArea(long areaId, boolean onlyActive) {
        return jdbc.sql("select exists (select 1 from masterdata.operation where area_id = :id and not deleted"
                        + (onlyActive ? " and status = 'ACTIVE'" : "") + ")")
                .param("id", areaId).query(Boolean.class).single();
    }

    /** 节点所属的厂区 ID（厂区返回自己）。 */
    private Long siteOf(PlantUnit unit) {
        PlantUnit current = unit;
        for (int i = 0; current != null && current.getKind() != PlantUnitKind.SITE && i < 10; i++) {
            current = mapper.selectById(current.getParentId());
        }
        return current == null ? null : current.getId();
    }

    private List<PlantUnit> descendants(long id) {
        List<PlantUnit> result = new ArrayList<>();
        List<Long> level = List.of(id);
        while (!level.isEmpty()) {
            List<PlantUnit> children = mapper.selectList(Wrappers.<PlantUnit>lambdaQuery().in(PlantUnit::getParentId, level));
            result.addAll(children);
            level = children.stream().map(PlantUnit::getId).toList();
        }
        return result;
    }

    private Map<Long, PlantUnit> loadAll() {
        Map<Long, PlantUnit> all = new HashMap<>();
        mapper.selectList(Wrappers.lambdaQuery()).forEach(u -> all.put(u.getId(), u));
        return all;
    }

    private static List<PlantUnit> targets(List<Long> ids, Map<Long, PlantUnit> all) {
        return new ArrayList<>(ids.stream().distinct().map(id -> {
            PlantUnit unit = all.get(id);
            if (unit == null) {
                throw BusinessException.notFound("masterdata.plant.notFound", id);
            }
            return unit;
        }).toList());
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<PlantUnit>lambdaQuery().eq(PlantUnit::getCode, code));
    }

    private PlantUnit load(long id) {
        PlantUnit unit = mapper.selectById(id);
        if (unit == null) {
            throw BusinessException.notFound("masterdata.plant.notFound", id);
        }
        return unit;
    }

    /** 只对某种节点有意义的字段，其他节点一律存空。 */
    private static void apply(PlantUnit unit, String name, LineType lineType, String address, String remark,
                              Map<String, Object> ext) {
        unit.setName(StringUtils.hasText(name) ? name.strip() : null);
        unit.setLineType(unit.getKind() == PlantUnitKind.LINE ? lineType : null);
        unit.setAddress(unit.getKind() == PlantUnitKind.SITE && StringUtils.hasText(address) ? address.strip() : null);
        unit.setRemark(StringUtils.hasText(remark) ? remark.strip() : null);
        unit.setExt(ext == null ? Map.of() : ext);
    }
}
