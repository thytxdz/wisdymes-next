package com.wisdytech.mes.masterdata.plant;

import com.wisdytech.mes.masterdata.PlantDirectory;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * {@link PlantDirectory} 的实现：只读查询产线。
 */
@Component
class PlantDirectoryQueries implements PlantDirectory {

    private final JdbcClient jdbc;

    PlantDirectoryQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public List<LineRef> lines() {
        return jdbc.sql("""
                        select id, code, name, status from masterdata.plant_unit
                        where kind = 'LINE' and not deleted order by code""")
                .query((rs, i) -> new LineRef(rs.getLong(1), rs.getString(2), rs.getString(3),
                        DataStatus.valueOf(rs.getString(4))))
                .list();
    }
}
