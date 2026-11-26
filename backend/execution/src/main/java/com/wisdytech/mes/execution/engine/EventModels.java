package com.wisdytech.mes.execution.engine;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * 标准设备事件（第 6.2 节）和处理结果。
 */
public final class EventModels {

    private EventModels() {
    }

    /**
     * 事件类型：进站、出站、一步过站（进站后马上出站，结果默认 OK；工位终端和不分进出站的设备用）。
     * 绑定、投料、状态、报警、参数、计数以后加
     */
    public enum EventType { IN, OUT, PASS }

    /** 事件来源：工位终端（人工操作，必须有人登录工位）；其他来源都按设备处理 */
    public static final String SOURCE_TERMINAL = "TERMINAL";

    /**
     * 一个设备事件。一次可以带很多个在制品（整托），逐个返回结果。
     *
     * @param offline    离线期间产生、事后补传的；这时用设备时间算过站时间
     * @param rawPayload 原样保存的业务内容
     */
    public record DeviceEvent(UUID eventId, String source, String lineCode, String equipmentCode, String stationCode,
                              EventType type, OffsetDateTime deviceTime, boolean offline, int schemaVersion,
                              List<UnitCommand> units, String rawPayload) {
    }

    /**
     * 事件里的一个在制品。
     *
     * @param result 出站结果 OK / NG（进站不用填）
     * @param ngCode 出站 NG 时的不良代码
     * @param params 出站结果参数（JSON 文本，原样保存）
     */
    public record UnitCommand(String code, String result, String ngCode, String params) {
    }

    /**
     * 一个在制品的处理结果。拒绝时 errorCode 是翻译键，args 依次填进说明。
     *
     * @param state     处理后的在制品状态
     * @param operation 进站时是这道工序；拒绝"工序不对"时是应该去的工序
     */
    public record UnitOutcome(String code, boolean ok, String state, String operation, String errorCode,
                              List<String> args) {

        static UnitOutcome ok(String code, String state, String operation) {
            return new UnitOutcome(code, true, state, operation, null, List.of());
        }

        static UnitOutcome rejected(String code, Rejected r) {
            return new UnitOutcome(code, false, null, null, r.code(), r.args());
        }
    }

    /**
     * 整个事件的处理结果。errorCode 不为空时整个事件被拒绝（例如设备不认识），units 里每一个都是拒绝。
     *
     * @param duplicate 这个 event_id 以前处理过，这是第一次的结果
     */
    public record EventOutcome(UUID eventId, boolean duplicate, String errorCode, List<String> errorArgs,
                               List<UnitOutcome> units) {
    }

    /** 拒绝：在写任何数据之前抛出，所以不需要回滚 */
    static final class Rejected extends RuntimeException {

        private final String code;
        private final List<String> args;

        Rejected(String code, Object... args) {
            super(code, null, false, false);
            this.code = code;
            this.args = Arrays.stream(args).map(String::valueOf).toList();
        }

        String code() {
            return code;
        }

        List<String> args() {
            return args;
        }
    }

    /**
     * 一次事件的现场：哪台设备、哪个工位、哪条产线、做哪道工序，什么时候、哪个班次和生产日。
     */
    record Station(long equipmentId, String equipmentCode, long stationId, String stationCode, long lineId,
                   long operationId, String operationCode, UUID eventId, OffsetDateTime time,
                   LocalDate productionDay, Long shiftId, boolean offline, Long operatorId, Long teamId) {
    }
}
