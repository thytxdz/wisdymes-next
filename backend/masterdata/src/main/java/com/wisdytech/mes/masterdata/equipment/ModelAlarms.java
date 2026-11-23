package com.wisdytech.mes.masterdata.equipment;

import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.AlarmInput;
import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.AlarmView;
import com.wisdytech.mes.platform.BusinessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 设备型号的告警代码（2026-11-21 决策）：告警号是设备厂家定的，按型号维护；随型号一起整体保存。
 * 厂家给的告警表一般有几百行，页面上可以从 Excel 粘贴、从别的型号复制。
 */
@Component
class ModelAlarms {

    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    ModelAlarms(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    List<AlarmView> of(long modelId) {
        return jdbc.sql("""
                        select code, names::text, level, handling from masterdata.equipment_model_alarm
                        where model_id = :m order by sort_order, code""")
                .param("m", modelId)
                .query((rs, i) -> new AlarmView(rs.getString(1), json.readValue(rs.getString(2), NAMES),
                        AlarmLevel.valueOf(rs.getString(3)), rs.getString(4)))
                .list();
    }

    Map<Long, Integer> counts() {
        Map<Long, Integer> result = new HashMap<>();
        jdbc.sql("select model_id, count(*) from masterdata.equipment_model_alarm group by 1")
                .query((rs, i) -> result.put(rs.getLong(1), rs.getInt(2))).list();
        return result;
    }

    /** 检查并整体替换；inputs 为空（null）表示不改 */
    void save(long modelId, List<AlarmInput> inputs) {
        if (inputs == null) {
            return;
        }
        Set<String> codes = new HashSet<>();
        for (AlarmInput a : inputs) {
            String code = a.code().strip();
            if (!codes.add(code)) {
                throw new BusinessException("masterdata.equipmentModel.alarmCodeDuplicated", code);
            }
            if (a.names().values().stream().noneMatch(StringUtils::hasText)) {
                throw new BusinessException("masterdata.equipmentModel.alarmNameRequired", code);
            }
        }
        removeAll(modelId);
        for (int i = 0; i < inputs.size(); i++) {
            AlarmInput a = inputs.get(i);
            Map<String, String> names = new LinkedHashMap<>();
            a.names().forEach((tag, name) -> {
                if (StringUtils.hasText(name)) {
                    names.put(tag, name.strip());
                }
            });
            jdbc.sql("""
                            insert into masterdata.equipment_model_alarm (model_id, code, names, level, handling, sort_order)
                            values (:m, :code, cast(:names as jsonb), :level, :handling, :sort)""")
                    .param("m", modelId).param("code", a.code().strip()).param("names", json.writeValueAsString(names))
                    .param("level", (a.level() == null ? AlarmLevel.WARNING : a.level()).name())
                    .param("handling", StringUtils.hasText(a.handling()) ? a.handling().strip() : null)
                    .param("sort", (i + 1) * 10).update();
        }
    }

    void removeAll(long modelId) {
        jdbc.sql("delete from masterdata.equipment_model_alarm where model_id = :m").param("m", modelId).update();
    }
}
