package com.wisdytech.mes.masterdata;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 人员和班组的公开查询接口（2026-11-25，工位终端）：工位登录时按工牌或工号找人、按"工序资质要求"校验资质，
 * 算出当班班组；过站记录显示操作人和班组时按 ID 查名字。不能直接查主数据的表。
 */
public interface WorkforceDirectory {

    /** 按工牌卡号或工号找人（先按工牌，再按工号；已删除的找不到，离职的能找到，调用方检查 active） */
    Optional<EmployeeRef> findByBadgeOrNo(String badgeOrNo);

    List<EmployeeRef> findEmployees(Collection<Long> ids);

    /**
     * 这个人在这一天能不能做这道工序（2026-11-22 决策"工序资质要求"）：工序没设要求就不校验；设了要求，
     * 要有这道工序的技能，等级不低于要求，而且这一天在有效期内。
     */
    Qualification qualification(long employeeId, long operationId, LocalDate day);

    /**
     * 当班班组：负责这道工序、固定在这个班次、产线对得上（班组没限定产线 = 所有产线）的启用班组。
     * 按规则同一工序 + 班次（+ 产线）只有一个班组；没有配置时为空。
     */
    Optional<TeamRef> teamOnDuty(long operationId, long lineId, long shiftId);

    List<TeamRef> findTeams(Collection<Long> ids);

    /**
     * @param active 在职（离职的不能登录工位）
     */
    record EmployeeRef(long id, String employeeNo, String name, boolean active) {
    }

    record TeamRef(long id, String code, String name) {
    }

    /**
     * @param ok       可以做
     * @param reason   不能做的原因：NO_SKILL 没有这道工序的技能、LEVEL_LOW 等级不够、NOT_YET 还没到有效期、EXPIRED 已过期；
     *                 可以做时为空
     * @param level    这个人的等级（没有技能时为空）
     * @param minLevel 工序要求的最低等级（没设要求时为空）
     */
    record Qualification(boolean ok, String reason, Integer level, Integer minLevel, LocalDate validTo) {

        public static Qualification notRequired() {
            return new Qualification(true, null, null, null, null);
        }
    }
}
