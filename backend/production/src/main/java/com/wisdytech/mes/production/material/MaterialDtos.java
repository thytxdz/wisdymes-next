package com.wisdytech.mes.production.material;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 物料与线边（2026-11-26）的入参和出参：线边库、线边物料单（领料、补料、退料）、收料、线边库存。
 */
public final class MaterialDtos {

    private MaterialDtos() {
    }

    // ---------- 线边库 ----------

    /**
     * @param activate 新建时 true 表示保存并启用
     */
    public record SaveLineWarehouse(@NotBlank @Size(max = 64) String code, @Size(max = 200) String name,
                                    List<Long> lineIds, List<Long> operationIds, @Size(max = 500) String remark,
                                    Boolean activate, Integer version) {
    }

    @Schema(name = "LineSideLineRef")
    public record LineRef(long id, String code, String name) {
    }

    @Schema(name = "LineSideOperationRef")
    public record OperationRef(long id, String code, Map<String, String> names) {
    }

    /** 线边库维护页面的选项：启用的产线和工序 */
    public record LineWarehouseOptions(List<LineRef> lines, List<OperationRef> operations) {
    }

    /** 单据里选线边库用：启用的线边库 */
    public record WarehouseOption(long id, String code, String name) {
    }

    // ---------- 线边物料单 ----------

    public enum RequestType { PICK, SUPPLEMENT, RETURN }

    public enum RequestStatus { DRAFT, SUBMITTED, CLOSED, CANCELLED }

    /**
     * @param keyword 单号、工单号
     */
    public record RequestSearch(RequestType type, RequestStatus status, Long warehouseId, String keyword,
                                Integer page, Integer size) {
    }

    /** 可以领料的工单（已下达、生产中） */
    public record WorkOrderOption(long id, String code, String status, long materialId, String materialCode,
                                  String materialName, BigDecimal quantity, String unit) {
    }

    /**
     * 工单在这个线边库的物料计划（领料、补料时带出）。数量都是物料的基本单位。
     *
     * @param required  工单 BOM 里这个线边库服务的工序的需求量
     * @param issued    已经领的（其他没作废的领料、补料单：草稿和已提交按申请数，已关闭按实收数）
     * @param remaining 还能领的 = 需求 − 已领，最少 0
     */
    public record PlanLine(long materialId, String materialCode, String materialName, String unit,
                           BigDecimal required, BigDecimal issued, BigDecimal remaining) {
    }

    /**
     * 领料、补料、退料单的一行。领料、补料填物料，退料填批次（物料由批次带出）。
     */
    public record RequestLineInput(Long materialId, Long lotId, @NotNull @Positive BigDecimal quantity) {
    }

    /**
     * @param workOrderId 领料、补料必填；退料不填
     * @param reasonCode  补料、退料必填（提交时检查）
     */
    public record SaveRequest(@NotNull RequestType type, @NotNull Long warehouseId, Long workOrderId,
                              @Size(max = 64) String reasonCode, @Size(max = 500) String remark,
                              @NotEmpty @Valid List<RequestLineInput> lines, Integer version) {
    }

    @Schema(name = "MaterialRequestLineView")
    public record RequestLineView(long id, int lineNo, long materialId, String materialCode, String materialName,
                                  String unit, BigDecimal planQty, BigDecimal requestQty, BigDecimal receivedQty,
                                  Long lotId, String lotNo) {
    }

    @Schema(name = "MaterialRequestView")
    public record RequestView(long id, String code, RequestType type, RequestStatus status, long warehouseId,
                              String warehouseCode, String warehouseName, Long workOrderId, String workOrderCode,
                              String reasonCode, String reasonLabel, String remark, String submittedBy,
                              OffsetDateTime submittedAt, String closedBy, OffsetDateTime closedAt, int version,
                              String createdBy, OffsetDateTime createdAt, String updatedBy, OffsetDateTime updatedAt) {
    }

    @Schema(name = "MaterialReceiptView")
    public record ReceiptView(long id, long lineId, String materialCode, String lotNo, BigDecimal qty,
                              String createdBy, OffsetDateTime createdAt) {
    }

    @Schema(name = "MaterialRequestDetail")
    public record RequestDetail(RequestView request, List<RequestLineView> lines, List<ReceiptView> receipts) {
    }

    @Schema(name = "MaterialRequestVersion")
    public record VersionRequest(@NotNull Integer version) {
    }

    /**
     * 收料：每行可以收多个批次。
     */
    public record ReceiveEntry(@NotNull Long lineId, @NotBlank @Size(max = 100) String lotNo,
                               @NotNull @Positive BigDecimal quantity, @Size(max = 100) String supplierLot,
                               LocalDate mfgDate, LocalDate expiryDate) {
    }

    public record ReceiveRequest(@NotNull Integer version, @NotEmpty @Valid List<ReceiveEntry> entries) {
    }

    // ---------- 线边库存 ----------

    /**
     * 期初导入的一行（从 Excel 粘贴）：线边库编码、物料编码、批次号、数量（基本单位）、供应商批次、有效期至。
     */
    public record StockImportRow(String warehouseCode, String materialCode, String lotNo, String quantity,
                                 String supplierLot, String expiryDate) {
    }

    public record StockImportRequest(@NotEmpty List<StockImportRow> rows) {
    }

    @Schema(name = "LineStockImportResult")
    public record ImportResult(int created, int updated, List<String> errors) {
    }
}
