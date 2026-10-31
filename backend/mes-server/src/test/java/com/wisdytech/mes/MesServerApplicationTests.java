package com.wisdytech.mes;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class MesServerApplicationTests {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void startsAndAppliesMigrations() {
        Integer schemas = jdbc.queryForObject(
                "select count(*) from information_schema.schemata where schema_name = 'platform'", Integer.class);
        assertThat(schemas).isEqualTo(1);
    }
}
