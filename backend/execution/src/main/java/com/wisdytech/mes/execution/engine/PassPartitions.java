package com.wisdytech.mes.execution.engine;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 过站记录的月分区（第 7.1、7.3 节）：每天凌晨提前建好未来 3 个月的分区，启动时也检查一次。
 * 多个实例同时运行时用 ShedLock 保证只有一个在建。过期分区导出到冷数据层以后再做。
 */
@Component
class PassPartitions {

    private static final Logger log = LoggerFactory.getLogger(PassPartitions.class);
    private static final int MONTHS_AHEAD = 3;

    private final JdbcClient jdbc;

    PassPartitions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        ensure();
    }

    @Scheduled(cron = "0 17 2 * * *")
    @SchedulerLock(name = "execution.passPartitions", lockAtMostFor = "PT10M")
    void daily() {
        ensure();
    }

    private void ensure() {
        try {
            jdbc.sql("select execution.ensure_pass_partitions(:n)").param("n", MONTHS_AHEAD).query().singleRow();
        } catch (RuntimeException e) {
            // 两个实例同时启动时可能都在建同一个分区；没建成的那个下次再检查
            log.warn("创建过站记录分区失败：{}", e.getMessage());
        }
    }
}
