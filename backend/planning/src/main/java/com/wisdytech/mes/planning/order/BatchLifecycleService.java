package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.planning.BatchLifecycle;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link BatchLifecycle} 的实现：第一个在制品诞生时，批次、在制品所属的工单、批次所属的订单从"已下达"改成"生产中"。
 * 用带条件的更新，已经开工的不再改，重复调用没有副作用；改了状态就加版本号，管理端拿旧版本号的修改会被拒绝。
 */
@Service
class BatchLifecycleService implements BatchLifecycle {

    private final PlanningQueries q;

    BatchLifecycleService(PlanningQueries q) {
        this.q = q;
    }

    @Override
    @Transactional
    public void markStarted(long batchId, long workOrderId) {
        q.jdbc().sql("""
                        update planning.batch set started_at = coalesce(started_at, now()),
                            status = case when status = 'RELEASED' then 'IN_PROGRESS' else status end,
                            version = version + 1, updated_by = 'eip', updated_at = now()
                        where id = :id and not deleted and (started_at is null or status = 'RELEASED')""")
                .param("id", batchId).update();
        q.jdbc().sql("""
                        update planning.work_order set status = 'IN_PROGRESS', version = version + 1,
                            updated_by = 'eip', updated_at = now()
                        where id = :id and not deleted and status = 'RELEASED'""")
                .param("id", workOrderId).update();
        q.jdbc().sql("""
                        update planning.production_order set status = 'IN_PROGRESS', version = version + 1,
                            updated_by = 'eip', updated_at = now()
                        where id = (select order_id from planning.batch where id = :id) and not deleted
                            and status = 'RELEASED'""")
                .param("id", batchId).update();
    }
}
