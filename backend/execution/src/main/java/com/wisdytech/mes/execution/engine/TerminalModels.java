package com.wisdytech.mes.execution.engine;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 工位终端的接口数据（2026-11-25）。名字都带 Terminal 前缀，避免和别的模块同名的记录在接口文档里合并。
 */
public final class TerminalModels {

    private TerminalModels() {
    }

    /** 选工位用：有启用设备、设置了工序的工位 */
    public record TerminalStationOption(String code, String lineCode, String lineName, String operationCode,
                                        Map<String, String> operationNames) {
    }

    /**
     * 工位的现场情况：工位、产线、工序（NG 代码、人工结果参数）、设备和它们激活的批次、登录的人、本班计数。
     *
     * @param productionDay 现在的生产日（工厂时区）
     * @param shiftCode     现在的班次（不在任何班次里时为空）
     */
    public record TerminalContext(String stationCode, String lineCode, String lineName,
                                  TerminalOperation operation, List<TerminalEquipment> equipment,
                                  TerminalOperator operator, LocalDate productionDay, String shiftCode,
                                  TerminalCounters counters) {
    }

    public record TerminalOperation(String id, String code, Map<String, String> names, boolean codingPoint,
                                    List<TerminalNgCode> ngCodes, List<TerminalParam> resultParams) {
    }

    public record TerminalNgCode(String code, Map<String, String> names) {
    }

    /**
     * @param dataType NUMBER、TEXT、BOOLEAN
     */
    public record TerminalParam(String code, Map<String, String> names, String dataType, String unit,
                                Integer decimals, boolean required) {
    }

    /**
     * @param batch 设备当前激活的批次（没有激活时为空）
     */
    public record TerminalEquipment(String id, String code, String name, TerminalBatch batch) {
    }

    public record TerminalBatch(String id, String code, String status, String orderCode, String productCode,
                                String productName, OffsetDateTime activatedAt, String activatedBy) {
    }

    /**
     * 工位上登录的人（只返回本班次内有效的登录；没人登录时整个为空）。
     */
    public record TerminalOperator(String employeeId, String employeeNo, String name, String teamCode,
                                   String teamName, OffsetDateTime signedOnAt) {
    }

    /** 本班（现在的生产日 + 班次）在这个工位：进站数、合格出站数、NG 出站数 */
    public record TerminalCounters(long in, long ok, long ng) {
    }

    public record TerminalSignOn(@NotBlank @Size(max = 64) String badge) {
    }

    /**
     * 工位终端发的一次过站操作，按设备事件处理（来源 TERMINAL，规则和设备完全一样）。
     *
     * @param eventId       前端每次扫码生成一个，网络重试时不变，保证只处理一次
     * @param equipmentCode 这个工位上的哪台设备
     */
    public record TerminalEventRequest(@NotNull UUID eventId, @NotBlank String equipmentCode,
                                       @NotNull TerminalEventType type,
                                       @NotEmpty @Size(max = 300) List<@Valid TerminalUnit> units) {
    }

    public enum TerminalEventType { IN, OUT, PASS }

    /**
     * @param result 出站、一步过站的结果 OK / NG（一步过站不填按 OK）
     * @param params 人工录入的结果参数（参数编码 → 值）
     */
    public record TerminalUnit(@NotBlank @Size(max = 128) String code, String result, String ngCode,
                               Map<String, Object> params) {
    }

    /**
     * 处理结果，和设备拿到的一样（说明已经按当前语言翻译好）。
     *
     * @param status OK、PARTIAL（一托里有的被拒绝）、REJECTED
     */
    public record TerminalEventResult(String eventId, boolean duplicate, String status, String errorCode,
                                      String message, List<TerminalUnitResult> results) {
    }

    /**
     * @param state     处理后的在制品状态（被拒绝时为空）
     * @param operation 这道工序（被拒绝时为空）
     */
    public record TerminalUnitResult(String code, String status, String state, String operation, String errorCode,
                                     String message) {
    }

    /** 在这个工位进站了还没出站的在制品 */
    public record TerminalWip(String code, String batchCode, String productCode, String productName,
                              OffsetDateTime inTime, String equipmentCode, String operatorName) {
    }

    /** 这个工位最近的过站记录 */
    public record TerminalPass(String unitCode, String batchCode, String equipmentCode, OffsetDateTime inTime,
                               OffsetDateTime outTime, String result, String ngCode, String operatorName) {
    }
}
