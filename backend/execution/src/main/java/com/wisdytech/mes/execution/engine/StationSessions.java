package com.wisdytech.mes.execution.engine;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;

/**
 * 工位上现在登录的人（2026-11-25，工位终端）。一个工位只有一条没结束的登录；它只在登录时的班次和生产日内有效，
 * 换班以后自动失效（不用定时任务去关，读的时候判断）。
 * <p>
 * 每个过站事件都要查一次，所以按工位缓存 2 秒；本进程里登录、退出时马上清掉缓存。多实例时别的实例最多晚 2 秒
 * 看到新登录的人（只影响设备事件过站记录上的操作人；工位终端发的事件和登录都在 mes-server，见待更新列表 U-054）。
 */
@Component
public class StationSessions {

    /**
     * @param shiftId 登录时的班次（不在任何班次里时为空）
     */
    public record OpenSession(long id, long stationId, long employeeId, Long teamId, Long shiftId,
                              LocalDate productionDay, OffsetDateTime signedOnAt, String signedOnBy) {

        /** 在这个班次、这个生产日还有效 */
        public boolean validAt(Long currentShiftId, LocalDate currentDay) {
            return Objects.equals(shiftId, currentShiftId) && productionDay.equals(currentDay);
        }
    }

    private final JdbcClient jdbc;
    private final Cache<Long, Optional<OpenSession>> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(2)).maximumSize(10_000).build();

    StationSessions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 工位上没结束的登录（可能已经过了班次，调用方用 {@link OpenSession#validAt} 判断） */
    public Optional<OpenSession> open(long stationId) {
        return cache.get(stationId, this::load);
    }

    /** 在这个班次、这个生产日有效的登录 */
    public Optional<OpenSession> valid(long stationId, Long shiftId, LocalDate day) {
        return open(stationId).filter(s -> s.validAt(shiftId, day));
    }

    /** 不经过缓存，加锁读（登录、退出时用） */
    Optional<OpenSession> lockOpen(long stationId) {
        return jdbc.sql(SELECT + " for update").param("station", stationId).query(StationSessions::row).optional();
    }

    public void evict(long stationId) {
        cache.invalidate(stationId);
    }

    public void evictAll() {
        cache.invalidateAll();
    }

    private Optional<OpenSession> load(long stationId) {
        return jdbc.sql(SELECT).param("station", stationId).query(StationSessions::row).optional();
    }

    private static final String SELECT = """
            select id, station_id, employee_id, team_id, shift_id, production_day, signed_on_at, signed_on_by
            from execution.station_session where station_id = :station and signed_off_at is null""";

    private static OpenSession row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new OpenSession(rs.getLong(1), rs.getLong(2), rs.getLong(3), (Long) rs.getObject(4),
                (Long) rs.getObject(5), rs.getObject(6, LocalDate.class), rs.getObject(7, OffsetDateTime.class),
                rs.getString(8));
    }
}
