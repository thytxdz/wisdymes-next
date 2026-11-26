package com.wisdytech.mes.execution.eip;

import com.wisdytech.mes.execution.engine.EventModels.DeviceEvent;
import com.wisdytech.mes.execution.engine.EventModels.EventOutcome;
import com.wisdytech.mes.execution.engine.EventModels.EventType;
import com.wisdytech.mes.execution.engine.EventModels.UnitCommand;
import com.wisdytech.mes.execution.engine.EventModels.UnitOutcome;
import com.wisdytech.mes.execution.engine.EventService;
import com.wisdytech.mes.platform.BusinessException;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 设备事件接口（第 6.2 节，第一版只有进站 IN、出站 OUT）。只在 eip 进程里注册（{@code wisdymes.eip.enabled=true}），
 * 不出现在管理端的接口文档里。
 * <pre>
 * POST /eip/v1/events      请求头 X-EIP-Token、Accept-Language（zh-CN / en-US）
 * {
 *   "event_id": "0193…（UUIDv7，设备端生成，重发时不变）",
 *   "source": "HOST",  "line_code": "M1-ASSY",  "equipment_code": "EQ023",  "station_code": "WIND-01",
 *   "event_type": "IN" | "OUT",  "device_time": "2026-11-25T10:00:00+01:00",  "offline": false,
 *   "schema_version": 1,
 *   "payload": { "units": [ {"code": "C0001"},
 *                           {"code": "C0002", "result": "NG", "ng_code": "W01", "params": {"thickness": 1.2}} ] }
 * }
 * </pre>
 * 可以一次发一个事件，也可以发事件数组；返回对应的一个结果或结果数组。每个在制品单独返回 OK / REJECTED。
 */
@Hidden
@RestController
@RequestMapping("/eip/v1")
@ConditionalOnProperty(name = "wisdymes.eip.enabled", havingValue = "true")
class EipController {

    private static final int MAX_UNITS = 300;

    private final EventService events;
    private final JsonMapper json;
    private final MessageSource messages;

    EipController(EventService events, JsonMapper json, MessageSource messages) {
        this.events = events;
        this.json = json;
        this.messages = messages;
    }

    @PostMapping("/events")
    JsonNode post(@RequestBody JsonNode body) {
        Locale locale = LocaleContextHolder.getLocale();
        if (body.isArray()) {
            ArrayNode out = json.createArrayNode();
            for (JsonNode e : body) {
                out.add(render(events.handle(parse(e)), locale));
            }
            return out;
        }
        return render(events.handle(parse(body)), locale);
    }

    // ---------- 请求 ----------

    private DeviceEvent parse(JsonNode n) {
        if (n == null || !n.isObject()) {
            throw invalid("event");
        }
        UUID id;
        try {
            id = UUID.fromString(required(n, "event_id"));
        } catch (IllegalArgumentException e) {
            throw invalid("event_id");
        }
        EventType type;
        try {
            type = EventType.valueOf(required(n, "event_type").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw invalid("event_type");
        }
        OffsetDateTime deviceTime = null;
        String dt = optional(n, "device_time");
        if (dt != null) {
            try {
                deviceTime = OffsetDateTime.parse(dt);
            } catch (DateTimeParseException e) {
                throw invalid("device_time");
            }
        }
        boolean offline = n.path("offline").asBoolean(false);
        if (offline && deviceTime == null) {
            throw invalid("device_time");
        }
        JsonNode payload = n.path("payload");
        JsonNode unitNodes = payload.path("units");
        if (!unitNodes.isArray() || unitNodes.isEmpty() || unitNodes.size() > MAX_UNITS) {
            throw invalid("payload.units");
        }
        List<UnitCommand> units = new ArrayList<>(unitNodes.size());
        for (JsonNode u : unitNodes) {
            if (u.isString()) {
                units.add(new UnitCommand(u.asString(), null, null, null));
            } else {
                JsonNode params = u.get("params");
                units.add(new UnitCommand(optional(u, "code"), optional(u, "result"), optional(u, "ng_code"),
                        params == null || params.isNull() ? null : json.writeValueAsString(params)));
            }
        }
        return new DeviceEvent(id, optional(n, "source"), optional(n, "line_code"), required(n, "equipment_code"),
                optional(n, "station_code"), type, deviceTime, offline, n.path("schema_version").asInt(1), units,
                json.writeValueAsString(payload));
    }

    private static String required(JsonNode n, String field) {
        String v = optional(n, field);
        if (v == null) {
            throw invalid(field);
        }
        return v;
    }

    private static String optional(JsonNode n, String field) {
        JsonNode v = n.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asString().strip();
        return s.isEmpty() ? null : s;
    }

    private static BusinessException invalid(String field) {
        return new BusinessException("execution.eip.invalid", field);
    }

    // ---------- 返回 ----------

    private ObjectNode render(EventOutcome o, Locale locale) {
        ObjectNode root = json.createObjectNode();
        root.put("event_id", o.eventId().toString());
        root.put("duplicate", o.duplicate());
        long rejected = o.units().stream().filter(u -> !u.ok()).count();
        root.put("status", o.errorCode() != null || (rejected > 0 && rejected == o.units().size()) ? "REJECTED"
                : rejected > 0 ? "PARTIAL" : "OK");
        if (o.errorCode() != null) {
            root.put("error_code", o.errorCode());
            root.put("message", text(o.errorCode(), o.errorArgs(), locale));
        }
        ArrayNode units = root.putArray("results");
        for (UnitOutcome u : o.units()) {
            ObjectNode n = units.addObject();
            n.put("code", u.code());
            n.put("status", u.ok() ? "OK" : "REJECTED");
            if (u.ok()) {
                n.put("state", u.state());
                n.put("operation", u.operation());
            } else {
                n.put("error_code", u.errorCode());
                n.put("message", text(u.errorCode(), u.args(), locale));
            }
        }
        return root;
    }

    private String text(String code, List<String> args, Locale locale) {
        return messages.getMessage(code, args.toArray(), code, locale);
    }
}
