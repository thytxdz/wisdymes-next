package com.wisdytech.mes.platform.dict;

import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.config.I18nProperties;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.MessageSource;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 业务字典的初始值（2026-11-17）：启动时，声明了初始值、但一个值都还没有过（包括删除过的）的业务字典，
 * 按初始值建好并启用。之后完全由客户维护：客户删掉的值不会再建回来。
 * 多个实例同时启动时用数据库锁排队，只会建一次。
 */
@Component
class DictSeeder {

    private final List<Dictionary> dictionaries;
    private final DictMappers.DictValueMapper values;
    private final JdbcClient jdbc;
    private final MessageSource messages;
    private final I18nProperties i18n;

    DictSeeder(List<Dictionary> dictionaries, DictMappers.DictValueMapper values, JdbcClient jdbc,
               MessageSource messages, I18nProperties i18n) {
        this.dictionaries = dictionaries;
        this.values = values;
        this.jdbc = jdbc;
        this.messages = messages;
        this.i18n = i18n;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seed() {
        for (Dictionary dict : dictionaries) {
            if (dict.kind() != Dictionary.Kind.BUSINESS || dict.initialValues().isEmpty()) {
                continue;
            }
            jdbc.sql("select pg_advisory_xact_lock(hashtext(:key))").param("key", "platform.dict_value:" + dict.code())
                    .query().singleValue();
            Long existing = jdbc.sql("select count(*) from platform.dict_value where dict_code = :code")
                    .param("code", dict.code()).query(Long.class).single();
            if (existing > 0) {
                continue;
            }
            List<String> initial = dict.initialValues();
            for (int i = 0; i < initial.size(); i++) {
                String value = initial.get(i);
                Map<String, Object> names = new LinkedHashMap<>();
                String key = "dict.value." + dict.code() + "." + value;
                i18n.supported().forEach(l -> names.put(l.toLanguageTag(), messages.getMessage(key, null, value, l)));
                DictValue row = new DictValue();
                row.setDictCode(dict.code());
                row.setCode(value);
                row.setNames(names);
                row.setSortOrder((i + 1) * 10);
                row.setStatus(DataStatus.ACTIVE);
                values.insert(row);
            }
        }
    }
}
