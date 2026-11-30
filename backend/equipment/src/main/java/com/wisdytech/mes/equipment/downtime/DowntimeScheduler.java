package com.wisdytech.mes.equipment.downtime;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每 30 秒检查一次心跳：超时的设备改为"通讯中断"（多实例只有一个执行）。
 */
@Component
class DowntimeScheduler {

    private static final Logger log = LoggerFactory.getLogger(DowntimeScheduler.class);

    private final DowntimeService downtimes;

    DowntimeScheduler(DowntimeService downtimes) {
        this.downtimes = downtimes;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
    @SchedulerLock(name = "equipment.heartbeat")
    void checkHeartbeat() {
        try {
            int n = downtimes.markOffline();
            if (n > 0) {
                log.info("心跳超时，改为通讯中断：{} 台", n);
            }
        } catch (RuntimeException e) {
            log.error("检查设备心跳失败", e);
        }
    }
}
