package com.wisdytech.mes.platform.data;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 扩展字段 {@code ext}（PostgreSQL JSONB）和 Java {@code Map} 之间的转换（第 7.6 节）。
 * <p>
 * 用法：实体类加 {@code @TableName(autoResultMap = true)}，字段加
 * {@code @TableField(typeHandler = JsonbMapTypeHandler.class)}。
 */
public class JsonbMapTypeHandler extends BaseTypeHandler<Map<String, Object>> {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {
    };

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, Map<String, Object> value, JdbcType jdbcType)
            throws SQLException {
        // 以"未指定类型"传给数据库，由 PostgreSQL 自己转换成 jsonb
        ps.setObject(i, JSON.writeValueAsString(value), Types.OTHER);
    }

    @Override
    public Map<String, Object> getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return parse(rs.getString(columnName));
    }

    @Override
    public Map<String, Object> getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return parse(rs.getString(columnIndex));
    }

    @Override
    public Map<String, Object> getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return parse(cs.getString(columnIndex));
    }

    private static Map<String, Object> parse(String json) {
        return json == null ? null : JSON.readValue(json, MAP);
    }
}
