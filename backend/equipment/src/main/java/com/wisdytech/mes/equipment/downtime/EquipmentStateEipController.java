package com.wisdytech.mes.equipment.downtime;

import com.wisdytech.mes.equipment.downtime.DowntimeDtos.RunState;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StateOutcome;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.StateReport;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * 设备状态上报接口（2026-11-29，只在 eip 进程里）：上位机 / 采集网关报设备的物理状态，定时重复发同样的状态就是心跳。
 * 发出即可，不影响生产；和进出站一样用请求头 {@code X-EIP-Token} 鉴权。
 * <pre>
 * POST /eip/v1/equipment-states
 * { "equipment_code": "EQ-001", "state": "DOWN", "alarm_code": "E102", "device_time": "2026-11-29T08:00:00+08:00" }
 * </pre>
 * state 是 RUN 运行 / IDLE 待机 / DOWN 停机；可以发一个，也可以发数组，返回对应的一个或数组结果。
 * 建议状态变化时马上发，没变化时每 30 秒发一次（心跳超时默认 120 秒，可在系统配置里改）。
 */
@Hidden
@RestController
@RequestMapping("/eip/v1")
@ConditionalOnProperty(name = "wisdymes.eip.enabled", havingValue = "true")
class EquipmentStateEipController {

    private static final int MAX_BATCH = 500;

    private final DowntimeService service;
    private final JsonMapper json;
    private final MessageSource messages;

    EquipmentStateEipController(DowntimeService service, JsonMapper json, MessageSource messages) {
        this.service = service;
        this.json = json;
        this.messages = messages;
    }

    @PostMapping("/equipment-states")
    JsonNode post(@RequestBody JsonNode body) {
        if (body.isArray()) {
            ArrayNode out = json.createArrayNode();
            int n = 0;
            for (JsonNode e : body) {
                out.add(n++ < MAX_BATCH ? handle(e) : render(new StateOutcome(false, false, "equipment.eip.invalid"),
                        "batch > " + MAX_BATCH));
            }
            return out;
        }
        return handle(body);
    }

    private ObjectNode handle(JsonNode n) {
        if (n == null || !n.isObject()) {
            return render(new StateOutcome(false, false, "equipment.eip.invalid"), "body");
        }
        String code = text(n, "equipment_code");
        RunState state;
        try {
            String s = text(n, "state");
            state = s == null ? null : RunState.valueOf(s.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return render(new StateOutcome(false, false, "equipment.eip.invalid"), "state");
        }
        OffsetDateTime time = null;
        String dt = text(n, "device_time");
        if (dt != null) {
            try {
                time = OffsetDateTime.parse(dt);
            } catch (DateTimeParseException e) {
                return render(new StateOutcome(false, false, "equipment.eip.invalid"), "device_time");
            }
        }
        if (code == null || state == null || state == RunState.OFFLINE) {
            return render(new StateOutcome(false, false, "equipment.eip.invalid"),
                    code == null ? "equipment_code" : "state");
        }
        return render(service.ingest(new StateReport(code, state, text(n, "alarm_code"), time)), code);
    }

    private ObjectNode render(StateOutcome o, String arg) {
        ObjectNode out = json.createObjectNode();
        out.put("ok", o.ok());
        if (o.stale()) {
            out.put("stale", true);
        }
        if (o.errorCode() != null) {
            out.put("error_code", o.errorCode());
            out.put("message", messages.getMessage(o.errorCode(), new Object[] {arg}, o.errorCode(),
                    LocaleContextHolder.getLocale()));
        }
        return out;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() || v.asString().isBlank() ? null : v.asString().strip();
    }
}
