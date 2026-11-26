package com.wisdytech.mes.planning.order;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 生产订单、生产工单、生产批次的入参出参（2026-11-24 决策）。
 */
public final class OrderDtos {

    private OrderDtos() {
    }

    /** 订单和工单的状态：草稿、已下达、生产中、已完工（最终状态） */
    public enum OrderStatus { DRAFT, RELEASED, IN_PROGRESS, COMPLETED }

    /** 批次状态：草稿、已下达（可以被设备激活）、生产中、暂停、已完工 */
    public enum BatchStatus { DRAFT, RELEASED, IN_PROGRESS, PAUSED, COMPLETED }

    /** 分批方式：整单一批（下达时自动建一个批次）、手动分批 */
    public enum BatchMode { SINGLE, MANUAL }

    public enum Source { MES, ERP }

    /** 裂变原因：工艺变更、物料验证、其他 */
    public enum SplitReason { PROCESS_CHANGE, MATERIAL_TRIAL, OTHER }

    public record ProductRef(long id, String code, String name, String spec, String unit) {
    }

    // ---------- 订单 ----------

    /**
     * @param keyword   订单号
     * @param productId 产品
     * @param statuses  不传是全部
     */
    public record OrderSearch(String keyword, Long productId, List<OrderStatus> statuses, Long planId,
                              Integer page, Integer size) {
    }

    /**
     * 订单列表的一行。
     *
     * @param batchQuantity     批次计划数量合计（不含裂变批次）
     * @param completedQuantity 完成数 = 最后一个工段（顶层工单）的合格产出
     */
    public record OrderView(long id, String code, Long planId, String planCode, ProductRef product,
                            BigDecimal quantity, LocalDate planStart, LocalDate planEnd,
                            Source source, BatchMode batchMode, OrderStatus status, int workOrderCount,
                            int batchCount, BigDecimal batchQuantity, BigDecimal completedQuantity,
                            String shortReason, String releasedBy, OffsetDateTime releasedAt, String completedBy,
                            OffsetDateTime completedAt, String remark, OffsetDateTime createdAt, int version) {
    }

    public record OrderDetail(OrderView order, List<WorkOrderView> workOrders, List<BatchView> batches) {
    }

    /**
     * 新建、修改订单。草稿可以改全部；下达后只能改计划日期、所属计划和备注。
     *
     * @param code 订单号，空着就按编码规则生成
     */
    public record OrderInput(@Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9._-]*$",
                                     message = "{planning.order.codeInvalid}") String code,
                             Long planId,
                             @NotNull Long productId,
                             @NotNull @DecimalMin(value = "0", inclusive = false,
                                     message = "{planning.quantityPositive}") BigDecimal quantity,
                             LocalDate planStart, LocalDate planEnd,
                             @Size(max = 500) String remark,
                             Integer version) {
    }

    /** 完工：完成数不够订单数量时必须填短交原因 */
    public record CompleteRequest(@Size(max = 500) String shortReason, Integer version) {
    }

    public record VersionRequest(Integer version) {
    }

    // ---------- 下达预览 ----------

    public record RouteOption(long id, String revision, Map<String, String> names) {
    }

    /**
     * 下达时会拆出来的一个工单（按 BOM 层级）。
     *
     * @param path       在 BOM 树里的位置，例如 "0" 是顶层、"0.2" 是顶层 BOM 第 3 行展开的半成品
     * @param bomRevision 当前使用的 BOM 版本，没有 BOM 时为空（只提示，不阻止）
     * @param routes     可选的工艺流程（已启用的版本），第一个是默认
     * @param problems   不能下达的原因（翻译好的文字），例如没有启用的工艺流程、单位换算不了
     */
    public record ReleaseNode(String path, int level, ProductRef material, BigDecimal quantity, String unit,
                              String bomRevision, List<RouteOption> routes, List<String> problems) {
    }

    public record ReleasePreview(List<ReleaseNode> nodes) {
    }

    /**
     * @param routes   每个节点（path）选的工艺流程，不传用默认
     * @param excluded 不在这张订单里生产的半成品节点（例如极卷按库存备货），它下面的节点也一起去掉
     */
    public record ReleaseRequest(Map<String, Long> routes, List<String> excluded, Integer version) {
    }

    // ---------- 工单 ----------

    /**
     * @param keyword    工单号
     * @param standalone 为真只看不属于订单的工单
     */
    public record WorkOrderSearch(String keyword, Long materialId, List<OrderStatus> statuses, Long orderId,
                                  Boolean standalone, Integer page, Integer size) {
    }

    /**
     * @param orderId  为空表示不属于订单（ERP 直接下发、又没带上级订单号）
     * @param parentId BOM 上一层的工单
     */
    public record WorkOrderView(long id, String code, Long orderId, String orderCode, Long parentId, int seq,
                                int bomLevel, ProductRef material, BigDecimal quantity, String unit,
                                String bomRevision, String routeRevision, Map<String, String> routeNames,
                                LocalDate planStart, LocalDate planEnd, Source source, BatchMode batchMode,
                                OrderStatus status, int batchCount, String shortReason, String remark,
                                OffsetDateTime createdAt, int version) {
    }

    public record BomLineView(int lineNo, String operationCode, long materialId, String materialCode,
                              String materialName, String materialType, BigDecimal quantity, String unit,
                              BigDecimal processLoss, BigDecimal operationalLoss, BigDecimal fixedLoss,
                              BigDecimal standardQuantity, BigDecimal requiredQuantity, boolean allowMix,
                              List<Map<String, Object>> alternates, Long childWorkOrderId, String childWorkOrderCode) {
    }

    @Schema(name = "OrderStepView")
    public record StepView(long id, long segmentId, String segmentKind, int segmentNo, int seq, long operationId,
                           String operationCode, Map<String, String> operationNames, BigDecimal yieldPercent,
                           String wipUnit) {
    }

    public record WorkOrderDetail(WorkOrderView workOrder, List<BomLineView> bom, List<StepView> steps,
                                  List<BatchView> batches) {
    }

    /**
     * 单独新建工单（不属于订单，例如 ERP 直接下发工单时的手工补录）。
     *
     * @param code    工单号，空着就按编码规则生成
     * @param routeId 工艺流程版本，空着用最新启用的
     */
    public record WorkOrderInput(@Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9._-]*$",
                                         message = "{planning.order.codeInvalid}") String code,
                                 @NotNull Long materialId,
                                 @NotNull @DecimalMin(value = "0", inclusive = false,
                                         message = "{planning.quantityPositive}") BigDecimal quantity,
                                 Long routeId,
                                 LocalDate planStart, LocalDate planEnd,
                                 @Size(max = 500) String remark,
                                 Integer version) {
    }

    // ---------- 批次 ----------

    /** @param keyword 批次号 */
    public record BatchSearch(String keyword, List<BatchStatus> statuses, Long orderId, Long workOrderId,
                              Integer page, Integer size) {
    }

    /**
     * 批次 × 工单（例如 B01·正极）。
     *
     * @param quantity 计划数量（工单的单位）
     */
    public record BatchWorkOrderView(long workOrderId, String workOrderCode, ProductRef material, int bomLevel,
                                     BigDecimal quantity, String unit) {
    }

    /**
     * @param quantity       计划数量（有订单时按订单产品的单位，没有订单时按工单的单位）
     * @param startOperation 裂变批次从哪道工序开始
     */
    public record BatchView(long id, String code, Long orderId, String orderCode, Long parentId, String parentCode,
                            ProductRef product, BigDecimal quantity, String unit, LocalDate planStart,
                            LocalDate planEnd, BatchStatus status, SplitReason splitReason, String startOperationCode,
                            Map<String, String> startOperationNames, String deviation,
                            List<MaterialChangeView> materialChanges, List<BatchWorkOrderView> workOrders,
                            OffsetDateTime startedAt, String releasedBy, OffsetDateTime releasedAt,
                            String completedBy, OffsetDateTime completedAt, String remark, int version) {
    }

    public record MaterialChangeView(String operationCode, Long fromMaterialId, String fromMaterialCode,
                                     long toMaterialId, String toMaterialCode, String remark) {
    }

    /** 工序计划：批次在每道工序的目标合格产出 */
    public record StepPlanView(long workOrderId, String workOrderCode, long stepId, int segmentNo, int seq,
                               long operationId, String operationCode, Map<String, String> operationNames, BigDecimal targetQuantity,
                               String unit) {
    }

    public record BatchDetail(BatchView batch, List<StepPlanView> stepPlans, List<BatchView> children) {
    }

    /**
     * 新建批次（手动分批）：orderId 和 workOrderId 填一个（没有订单的工单填 workOrderId）。
     *
     * @param code 批次号，空着就按编码规则生成
     */
    public record BatchInput(Long orderId, Long workOrderId,
                             @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9._-]*$",
                                     message = "{planning.batch.codeInvalid}") String code,
                             @NotNull @DecimalMin(value = "0", inclusive = false,
                                     message = "{planning.quantityPositive}") BigDecimal quantity,
                             LocalDate planStart, LocalDate planEnd,
                             @Size(max = 500) String remark,
                             Integer version) {
    }

    /**
     * 裂变：从父批次分出一个子批次（工艺变更、物料验证），从某道工序开始用新的物料或工艺。
     *
     * @param startOperationId 从哪道工序开始（订单工单里的工序）
     * @param quantity         子批次数量（和父批次同一个单位）
     * @param deviation        偏差内容：和父批次差在哪
     */
    public record SplitInput(@NotNull Long parentId, @NotNull Long startOperationId,
                             @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9._-]*$",
                                     message = "{planning.batch.codeInvalid}") String code,
                             @NotNull @DecimalMin(value = "0", inclusive = false,
                                     message = "{planning.quantityPositive}") BigDecimal quantity,
                             @NotNull SplitReason reason,
                             @Size(max = 1000) String deviation,
                             @Valid List<MaterialChangeInput> materialChanges,
                             LocalDate planStart, LocalDate planEnd,
                             @Size(max = 500) String remark) {
    }

    public record MaterialChangeInput(Long fromMaterialId, @NotNull Long toMaterialId,
                                      @Size(max = 200) String remark) {
    }

    public record SplitOption(long operationId, String operationCode, Map<String, String> operationNames,
                              long workOrderId, String workOrderCode, List<MaterialOption> bomMaterials) {
    }

    @Schema(name = "OrderMaterialOption")
    public record MaterialOption(long id, String code, String name) {
    }
}
