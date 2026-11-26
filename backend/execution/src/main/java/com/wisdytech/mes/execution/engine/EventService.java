package com.wisdytech.mes.execution.engine;

import com.wisdytech.mes.execution.engine.EventModels.DeviceEvent;
import com.wisdytech.mes.execution.engine.EventModels.EventOutcome;
import com.wisdytech.mes.execution.engine.EventModels.EventType;
import com.wisdytech.mes.execution.engine.EventModels.Rejected;
import com.wisdytech.mes.execution.engine.EventModels.Station;
import com.wisdytech.mes.execution.engine.EventModels.UnitCommand;
import com.wisdytech.mes.execution.engine.EventModels.UnitOutcome;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentPlacement;
import com.wisdytech.mes.masterdata.EquipmentDirectory.Placement;
import com.wisdytech.mes.masterdata.ShiftCatalog;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 处理一个设备事件（第 6.2、6.3 节）：一个短事务里登记事件（同一个 event_id 只处理一次）、找到设备和工位、
 * 逐个处理在制品、存下结果。
 * <p>
 * 去重：先 {@code insert ... on conflict do nothing}。两个实例同时收到同一个事件时，后到的会等先到的提交，
 * 然后发现已经有了，返回第一次的结果，不再处理。
 * <p>
 * 一托多颗：每颗的校验都在写数据之前做完（见 {@link StationEngine}），一颗被拒绝不影响其他颗，不需要保存点。
 */
@Service
public class EventService {

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final TransactionTemplate tx;
    private final ShopFloorSnapshot snapshot;
    private final StationEngine engine;
    private final StationSessions sessions;

    EventService(JdbcClient jdbc, JsonMapper json, TransactionTemplate tx, ShopFloorSnapshot snapshot,
                 StationEngine engine, StationSessions sessions) {
        this.jdbc = jdbc;
        this.json = json;
        this.tx = tx;
        this.snapshot = snapshot;
        this.engine = engine;
        this.sessions = sessions;
    }

    public EventOutcome handle(DeviceEvent event) {
        OffsetDateTime received = OffsetDateTime.now();
        EventOutcome outcome = tx.execute(status -> process(event, received));
        if (outcome == null) {
            throw new IllegalStateException("event not processed");
        }
        return outcome;
    }

    private EventOutcome process(DeviceEvent e, OffsetDateTime received) {
        int inserted = jdbc.sql("""
                        insert into execution.device_event (event_id, event_type, source, line_code, equipment_code,
                            station_code, device_time, received_at, offline, payload)
                        values (:id, :type, :source, :line, :eq, :station, :deviceTime, :received, :offline,
                            cast(:payload as jsonb))
                        on conflict (event_id) do nothing""")
                .param("id", e.eventId()).param("type", e.type().name()).param("source", e.source())
                .param("line", e.lineCode()).param("eq", e.equipmentCode()).param("station", e.stationCode())
                .param("deviceTime", e.deviceTime()).param("received", received).param("offline", e.offline())
                .param("payload", e.rawPayload())
                .update();
        if (inserted == 0) {
            return previous(e.eventId());
        }
        EventOutcome outcome;
        try {
            Station st = station(e, received);
            List<UnitOutcome> units = new ArrayList<>(e.units().size());
            for (UnitCommand cmd : e.units()) {
                try {
                    units.add(switch (e.type()) {
                        case IN -> engine.in(st, cmd);
                        case OUT -> engine.out(st, cmd);
                        case PASS -> engine.pass(st, cmd);
                    });
                } catch (Rejected r) {
                    units.add(UnitOutcome.rejected(cmd == null ? null : cmd.code(), r));
                }
            }
            outcome = new EventOutcome(e.eventId(), false, null, List.of(), units);
        } catch (Rejected r) {
            List<UnitOutcome> units = e.units().stream()
                    .map(cmd -> UnitOutcome.rejected(cmd == null ? null : cmd.code(), r)).toList();
            outcome = new EventOutcome(e.eventId(), false, r.code(), r.args(), units);
        }
        jdbc.sql("update execution.device_event set result = cast(:r as jsonb) where event_id = :id")
                .param("r", json.writeValueAsString(store(outcome))).param("id", e.eventId()).update();
        return outcome;
    }

    /**
     * 找到设备、工位、产线、工序，算出过站时间、班次、生产日；工位上有人登录（本班次内）时带上操作人和当班班组。
     * 工位终端发的事件必须有人登录。
     */
    private Station station(DeviceEvent e, OffsetDateTime received) {
        EquipmentPlacement eq = snapshot.activeEquipment(e.equipmentCode())
                .orElseThrow(() -> new Rejected("execution.equipmentUnknown", e.equipmentCode()));
        Placement p;
        if (e.stationCode() != null && !e.stationCode().isBlank()) {
            p = eq.placements().stream().filter(x -> x.stationCode().equals(e.stationCode().strip())).findFirst()
                    .orElseThrow(() -> new Rejected("execution.stationNotOnEquipment", e.stationCode(), eq.code()));
        } else if (eq.placements().size() == 1) {
            p = eq.placements().getFirst();
        } else {
            throw new Rejected("execution.stationRequired", eq.code());
        }
        if (e.lineCode() != null && !e.lineCode().isBlank() && !e.lineCode().strip().equals(p.lineCode())) {
            throw new Rejected("execution.lineMismatch", e.lineCode(), p.stationCode());
        }
        if (p.operationId() == null) {
            throw new Rejected("execution.stationWithoutOperation", p.stationCode());
        }
        OffsetDateTime time = e.offline() && e.deviceTime() != null ? e.deviceTime() : received;
        ShiftCatalog.ShiftAt at = ShiftCatalog.locate(snapshot.shifts(),
                time.atZoneSameInstant(snapshot.zone()).toLocalDateTime());
        Long shiftId = at.shift() == null ? null : at.shift().id();
        StationSessions.OpenSession session = sessions.valid(p.stationId(), shiftId, at.productionDate())
                .orElse(null);
        if (session == null && EventModels.SOURCE_TERMINAL.equals(e.source())) {
            throw new Rejected("execution.noOperator", p.stationCode());
        }
        return new Station(eq.id(), eq.code(), p.stationId(), p.stationCode(), p.lineId(), p.operationId(),
                p.operationCode(), e.eventId(), time, at.productionDate(), shiftId, e.offline(),
                session == null ? null : session.employeeId(), session == null ? null : session.teamId());
    }

    // ---------- 结果的保存和读取（保存翻译键和参数，返回时按请求的语言翻译） ----------

    private ObjectNode store(EventOutcome o) {
        ObjectNode root = json.createObjectNode();
        if (o.errorCode() != null) {
            root.put("error", o.errorCode());
            ArrayNode args = root.putArray("args");
            o.errorArgs().forEach(args::add);
        }
        ArrayNode units = root.putArray("units");
        for (UnitOutcome u : o.units()) {
            ObjectNode n = units.addObject();
            n.put("code", u.code());
            n.put("ok", u.ok());
            n.put("state", u.state());
            n.put("operation", u.operation());
            n.put("error", u.errorCode());
            ArrayNode args = n.putArray("args");
            u.args().forEach(args::add);
        }
        return root;
    }

    private EventOutcome previous(UUID eventId) {
        String stored = jdbc.sql("select result::text from execution.device_event where event_id = :id")
                .param("id", eventId).query(String.class).optional().orElse(null);
        if (stored == null) {
            // 登记和结果在同一个事务里写，正常读不到没有结果的；以防万一按"正在处理"返回，设备稍后重发
            return new EventOutcome(eventId, true, "execution.eventInProgress", List.of(eventId.toString()), List.of());
        }
        JsonNode root = json.readTree(stored);
        List<UnitOutcome> units = new ArrayList<>();
        for (JsonNode n : root.path("units")) {
            units.add(new UnitOutcome(text(n, "code"), n.path("ok").asBoolean(), text(n, "state"),
                    text(n, "operation"), text(n, "error"), strings(n.path("args"))));
        }
        return new EventOutcome(eventId, true, text(root, "error"), strings(root.path("args")), units);
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asString();
    }

    private static List<String> strings(JsonNode array) {
        List<String> list = new ArrayList<>();
        array.forEach(v -> list.add(v.asString()));
        return list;
    }

    /** 测试用：马上丢掉内存快照 */
    public void refreshSnapshot() {
        snapshot.invalidateAll();
        sessions.evictAll();
    }
}
