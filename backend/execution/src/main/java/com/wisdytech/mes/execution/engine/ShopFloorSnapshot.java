package com.wisdytech.mes.execution.engine;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.wisdytech.mes.masterdata.EquipmentDirectory;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentPlacement;
import com.wisdytech.mes.masterdata.OperationCatalog;
import com.wisdytech.mes.masterdata.OperationCatalog.OperationRule;
import com.wisdytech.mes.masterdata.ShiftCatalog;
import com.wisdytech.mes.masterdata.ShiftCatalog.ShiftSlot;
import com.wisdytech.mes.planning.BatchDirectory;
import com.wisdytech.mes.planning.BatchDirectory.BatchState;
import com.wisdytech.mes.planning.WorkOrderRoutes;
import com.wisdytech.mes.planning.WorkOrderRoutes.RouteStep;
import com.wisdytech.mes.platform.SiteProfile;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * EIP 的内存快照（第 6.3 节）：进出站时不为主数据、流程快照、批次状态去查数据库。
 * <p>
 * 第一版用 Caffeine 加较短的过期时间，没有用 LISTEN/NOTIFY（平台还没有这个机制，见待更新列表）：
 * <ul>
 *   <li>设备和工位、工序、班次、工厂时区：30～60 秒过期；遇到不认识的设备编码时，最多每 2 秒强制重新加载一次，
 *       新加的设备不用等过期；</li>
 *   <li>工单流程快照：下达后不再改，按工单缓存 30 分钟（按最后使用时间计）；</li>
 *   <li>批次状态：2 秒过期——管理端暂停、完工后，最多 2 秒 EIP 就会拒绝；</li>
 *   <li>设备激活的批次<b>不缓存</b>，在制品诞生时每次查数据库（批次归属必须准确，一颗电芯只查一次）。</li>
 * </ul>
 */
@Component
class ShopFloorSnapshot {

    private static final String ALL = "all";

    private final EquipmentDirectory equipmentDirectory;
    private final OperationCatalog operationCatalog;
    private final ShiftCatalog shiftCatalog;
    private final SiteProfile site;
    private final WorkOrderRoutes routes;
    private final BatchDirectory batches;

    private final LoadingCache<String, Map<String, EquipmentPlacement>> equipment;
    private final AtomicLong equipmentLoadedAt = new AtomicLong();
    private final LoadingCache<String, Map<Long, OperationRule>> operations;
    private final LoadingCache<String, List<ShiftSlot>> shifts;
    private final LoadingCache<String, ZoneId> zone;
    private final LoadingCache<Long, Route> workOrderRoutes;
    private final Cache<Long, Optional<BatchState>> batchStates;

    ShopFloorSnapshot(EquipmentDirectory equipmentDirectory, OperationCatalog operationCatalog,
                      ShiftCatalog shiftCatalog, SiteProfile site, WorkOrderRoutes routes, BatchDirectory batches) {
        this.equipmentDirectory = equipmentDirectory;
        this.operationCatalog = operationCatalog;
        this.shiftCatalog = shiftCatalog;
        this.site = site;
        this.routes = routes;
        this.batches = batches;
        this.equipment = Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(30)).build(k -> loadEquipment());
        this.operations = Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(30)).build(k ->
                operationCatalog.all().stream().collect(Collectors.toMap(OperationRule::id, Function.identity())));
        this.shifts = Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(60)).build(k -> shiftCatalog.enabled());
        this.zone = Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(60)).build(k -> site.current().timeZone());
        this.workOrderRoutes = Caffeine.newBuilder().expireAfterAccess(Duration.ofMinutes(30)).maximumSize(5_000)
                .build(id -> routes.route(id).map(r -> new Route(r.materialId(), r.steps()))
                        .orElseGet(() -> new Route(0L, List.of())));
        this.batchStates = Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(2)).maximumSize(10_000).build();
    }

    private Map<String, EquipmentPlacement> loadEquipment() {
        Map<String, EquipmentPlacement> byCode = new HashMap<>();
        for (EquipmentPlacement e : equipmentDirectory.searchActive(null, null, null)) {
            byCode.put(e.code(), e);
        }
        equipmentLoadedAt.set(System.nanoTime());
        return Map.copyOf(byCode);
    }

    /** 启用的设备；不认识时最多每 2 秒重新加载一次 */
    Optional<EquipmentPlacement> activeEquipment(String code) {
        EquipmentPlacement e = equipment.get(ALL).get(code);
        if (e == null && System.nanoTime() - equipmentLoadedAt.get() > Duration.ofSeconds(2).toNanos()) {
            equipment.invalidate(ALL);
            e = equipment.get(ALL).get(code);
        }
        return Optional.ofNullable(e);
    }

    /** 挂在这个工位上的启用设备（工位终端用），按设备编码排序 */
    List<EquipmentPlacement> equipmentAtStation(String stationCode) {
        return equipment.get(ALL).values().stream()
                .filter(e -> e.placements().stream().anyMatch(p -> p.stationCode().equals(stationCode)))
                .sorted((a, b) -> a.code().compareTo(b.code()))
                .toList();
    }

    /** 全部启用设备（工位终端选工位用） */
    java.util.Collection<EquipmentPlacement> allEquipment() {
        return equipment.get(ALL).values();
    }

    OperationRule operation(long id) {
        return operations.get(ALL).get(id);
    }

    List<ShiftSlot> shifts() {
        return shifts.get(ALL);
    }

    ZoneId zone() {
        return zone.get(ALL);
    }

    Route route(long workOrderId) {
        return workOrderRoutes.get(workOrderId);
    }

    /** 批次状态（2 秒内的）；批次被删了为空 */
    Optional<BatchState> batchState(long batchId) {
        return batchStates.get(batchId, id -> batches.find(id).map(BatchDirectory.BatchSummary::status));
    }

    /** 测试和管理操作后用：马上丢掉全部快照 */
    void invalidateAll() {
        equipment.invalidateAll();
        operations.invalidateAll();
        shifts.invalidateAll();
        zone.invalidateAll();
        workOrderRoutes.invalidateAll();
        batchStates.invalidateAll();
    }

    /**
     * 一个工单的流程快照，按段、步骤排好。第一版只走正常段（SEGMENT）里的直线顺序：一段做完，本工单的流程就做完了
     * （段与段之间是不同的物料，例如浆料 → 涂布，要等上料、批次和时间窗做好以后再接上）。
     */
    record Route(long materialId, List<RouteStep> steps) {

        Optional<RouteStep> step(long stepId) {
            return steps.stream().filter(s -> s.id() == stepId).findFirst();
        }

        /** 这道工序、这条产线能做的正常段步骤，按段号、顺序取第一个 */
        Optional<RouteStep> find(long operationId, long lineId) {
            return steps.stream()
                    .filter(s -> "SEGMENT".equals(s.segmentKind()) && s.operationId() == operationId
                            && (s.lineIds().isEmpty() || s.lineIds().contains(lineId)))
                    .findFirst();
        }

        /** 同一段里的下一步；已经是这一段的最后一步时为空 */
        Optional<RouteStep> next(RouteStep current) {
            return steps.stream()
                    .filter(s -> s.segmentId() == current.segmentId() && s.seq() > current.seq())
                    .min((a, b) -> Integer.compare(a.seq(), b.seq()));
        }

        boolean isFirstOfSegment(RouteStep step) {
            return steps.stream().noneMatch(s -> s.segmentId() == step.segmentId() && s.seq() < step.seq());
        }
    }
}
