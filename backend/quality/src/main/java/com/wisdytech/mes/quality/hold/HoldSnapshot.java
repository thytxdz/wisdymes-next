package com.wisdytech.mes.quality.hold;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.wisdytech.mes.execution.UnitHolds;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * execution {@link UnitHolds} 端口的实现（2026-11-26）：进站时判断在制品有没有被冻结。
 * <p>
 * 进站每秒可能上千次，所以把"冻结中"的对象整体放在内存快照里，2 秒过期；本进程新建、放行、处置后马上清掉。
 * 别的进程（eip、其他 mes-server 实例）最多晚 2 秒看到新的冻结——冻结单页面上会说明这一点。
 */
@Component
class HoldSnapshot implements UnitHolds {

    private static final String ALL = "all";

    record Block(String holdCode, Long operationId) {
        boolean blocks(long op) {
            return operationId == null || operationId == op;
        }
    }

    record Snapshot(Map<Long, List<Block>> units, Map<Long, List<Block>> batches) {
    }

    private final JdbcClient jdbc;
    private final LoadingCache<String, Snapshot> cache;

    HoldSnapshot(JdbcClient jdbc) {
        this.jdbc = jdbc;
        this.cache = Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(2)).build(k -> load());
    }

    @Override
    public Optional<String> blocking(Long unitId, long batchId, long workOrderId, long operationId) {
        Snapshot s = cache.get(ALL);
        if (unitId != null) {
            Optional<String> hit = first(s.units().get(unitId), operationId);
            if (hit.isPresent()) {
                return hit;
            }
        }
        return first(s.batches().get(batchId), operationId);
    }

    void evict() {
        cache.invalidateAll();
    }

    private static Optional<String> first(List<Block> blocks, long operationId) {
        if (blocks == null) {
            return Optional.empty();
        }
        return blocks.stream().filter(b -> b.blocks(operationId)).map(Block::holdCode).findFirst();
    }

    private Snapshot load() {
        Map<Long, List<Block>> units = new HashMap<>();
        Map<Long, List<Block>> batches = new HashMap<>();
        jdbc.sql("""
                        select i.target_type, i.target_id, h.code, h.block_operation_id
                        from quality.hold_item i join quality.hold h on h.id = i.hold_id
                        where i.status = 'HELD' and i.target_type in ('UNIT', 'BATCH')""")
                .query((rs, i) -> {
                    Block b = new Block(rs.getString(3), (Long) rs.getObject(4));
                    Map<Long, List<Block>> target = "UNIT".equals(rs.getString(1)) ? units : batches;
                    target.computeIfAbsent(rs.getLong(2), k -> new ArrayList<>()).add(b);
                    return null;
                })
                .list();
        return new Snapshot(units, batches);
    }
}
