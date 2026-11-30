package com.wisdytech.mes.masterdata.process;

import com.wisdytech.mes.masterdata.ProcessSpecs;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link ProcessSpecs} 的实现（2026-11-29）：只读查询工序参数、工艺标准、配方、环境区。
 */
@Component
class ProcessSpecQueries implements ProcessSpecs {

    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    ProcessSpecQueries(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ParamSpec> operationParams(long operationId) {
        return jdbc.sql("""
                        select id, code, names::text, param_type, collect_mode, data_type, unit, special, judge
                          from masterdata.operation_param where operation_id = :op
                         order by case param_type when 'PRODUCT' then 0 when 'PROCESS' then 1 else 2 end, sort_order, code""")
                .param("op", operationId)
                .query((rs, i) -> new ParamSpec(rs.getLong(1), rs.getString(2), names(rs.getString(3)),
                        rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getBoolean(8),
                        rs.getBoolean(9)))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StandardSpec> activeStandard(long materialId) {
        Optional<Object[]> head = jdbc.sql("""
                        select id, revision, effective_date from masterdata.process_standard
                         where material_id = :m and status = 'ACTIVE' and not deleted
                           and (effective_date is null or effective_date <= current_date)
                         order by effective_date desc nulls last, revision desc limit 1""")
                .param("m", materialId)
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getString(2), rs.getObject(3, LocalDate.class)})
                .optional();
        return head.map(h -> {
            Map<Long, Limit> limits = new HashMap<>();
            jdbc.sql("""
                            select param_id, lower_limit, target, upper_limit, target_text
                              from masterdata.process_standard_item where standard_id = :s""")
                    .param("s", h[0])
                    .query((rs, i) -> limits.put(rs.getLong(1), new Limit(rs.getBigDecimal(2), rs.getBigDecimal(3),
                            rs.getBigDecimal(4), rs.getString(5))))
                    .list();
            return new StandardSpec((Long) h[0], (String) h[1], (LocalDate) h[2], limits);
        });
    }

    @Override
    @Transactional(readOnly = true)
    public List<RecipeSpec> activeRecipes(long materialId, long operationId) {
        List<Object[]> heads = jdbc.sql("""
                        select r.id, r.recipe_type, r.revision, r.effective_date, r.equipment_recipe_code, m.code
                          from masterdata.recipe r left join masterdata.equipment_model m on m.id = r.equipment_model_id
                         where r.material_id = :m and r.operation_id = :op and r.status = 'ACTIVE' and not r.deleted
                           and (r.effective_date is null or r.effective_date <= current_date)
                         order by r.recipe_type, r.effective_date desc nulls last""")
                .param("m", materialId).param("op", operationId)
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getObject(4, LocalDate.class), rs.getString(5), rs.getString(6)})
                .list();
        return heads.stream().map(h -> new RecipeSpec((Long) h[0], (String) h[1], (String) h[2], (LocalDate) h[3],
                (String) h[4], (String) h[5], jdbc.sql("""
                                select p.code, p.names::text, p.unit, rp.lower_limit, rp.target, rp.upper_limit,
                                       rp.target_text
                                  from masterdata.recipe_param rp join masterdata.operation_param p on p.id = rp.param_id
                                 where rp.recipe_id = :r order by rp.sort_order, p.code""")
                .param("r", h[0])
                .query((rs, i) -> new RecipeSetting(rs.getString(1), names(rs.getString(2)), rs.getString(3),
                        rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getString(7)))
                .list())).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EnvZoneSpec> envZoneOfStation(long stationId, OffsetDateTime at) {
        return jdbc.sql("""
                        select z.id, z.code, z.name, z.temperature_min, z.temperature_max, z.humidity_min,
                               z.humidity_max, z.dew_point_min, z.dew_point_max, z.particle_max
                          from masterdata.env_zone_station s join masterdata.env_zone z on z.id = s.zone_id
                         where s.station_id = :st and not z.deleted
                           and (s.valid_from is null or s.valid_from <= :at) and (s.valid_to is null or s.valid_to > :at)
                         order by s.valid_from desc nulls last limit 1""")
                .param("st", stationId).param("at", at)
                .query((rs, i) -> new EnvZoneSpec(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
                        rs.getBigDecimal(8), rs.getBigDecimal(9), rs.getBigDecimal(10)))
                .optional();
    }

    private Map<String, String> names(String text) {
        return text == null ? Map.of() : json.readValue(text, NAMES);
    }
}
