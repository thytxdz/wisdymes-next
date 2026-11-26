package com.wisdytech.mes.equipment.care;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每 10 分钟生成一次到期的点检、保养、校验任务（多实例只有一个执行）。
 */
@Component
class CareTaskScheduler {

    private static final Logger log = LoggerFactory.getLogger(CareTaskScheduler.class);

    private final CareTaskService tasks;

    CareTaskScheduler(CareTaskService tasks) {
        this.tasks = tasks;
    }

    @Scheduled(cron = "0 */10 * * * *")
    @SchedulerLock(name = "equipment.careGenerate")
    void generate() {
        try {
            CareDtos.GenerateResult r = tasks.generate();
            if (r.created() > 0 || r.merged() > 0) {
                log.info("生成检查任务：新建 {}，合并 {}", r.created(), r.merged());
            }
        } catch (RuntimeException e) {
            log.error("生成检查任务失败", e);
        }
    }
}
