package com.wisdytech.mes.masterdata.workforce;

import io.swagger.v3.oas.annotations.media.Schema;
import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 人员与班组接口的入参和出参。
 */
final class WorkforceDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";
    static final String COLOR_PATTERN = "^#[0-9A-Fa-f]{6}$";

    private WorkforceDtos() {
    }

    // ---------- 引用 ----------

    @Schema(name = "WorkforceRef")
    record Ref(long id, String code, String name, DataStatus status) {
    }

    /** 工序（名称多语言），带工段方便分组选择 */
    @Schema(name = "WorkforceOperationRef")
    record OperationRef(long id, String code, Map<String, String> names, DataStatus status, Long areaId,
                        String areaName) {
    }

    record EmployeeRef(long id, String employeeNo, String name) {
    }

    // ---------- 班次 ----------

    /**
     * @param crossesMidnight 结束时间早于开始时间（跨零点）
     * @param minutes         班次时长（分钟），扣掉休息前
     * @param teamCount       用这个班次的班组数
     */
    record ShiftView(long id, String code, String name, LocalTime startTime, LocalTime endTime,
                     boolean crossesMidnight, int minutes, String color, int sortOrder, boolean enabled,
                     List<BreakView> breaks, int teamCount, String remark, int version) {
    }

    record BreakView(LocalTime startTime, LocalTime endTime) {
    }

    record BreakInput(@NotNull LocalTime startTime, @NotNull LocalTime endTime) {
    }

    /** id 为空 = 新增；version 只对已有的班次有意义 */
    record ShiftInput(
            Long id,
            @NotBlank @Size(max = 32) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.shift.codeInvalid}") String code,
            @NotBlank @Size(max = 100) String name,
            @NotNull LocalTime startTime,
            @NotNull LocalTime endTime,
            @Pattern(regexp = COLOR_PATTERN) String color,
            Boolean enabled,
            @Size(max = 10) List<@Valid @NotNull BreakInput> breaks,
            @Size(max = 500) String remark,
            Integer version) {
    }

    /** 班次不多，整张表一起保存：列表里没有的已有班次会被删除（被班组用到的不能删） */
    record SaveShifts(@NotNull @Size(max = 20) List<@Valid @NotNull ShiftInput> shifts) {
    }

    /**
     * 现在是哪个班次、算哪个生产日（按工厂时区）。
     *
     * @param productionDate 生产日 = 班次开始那一天；不在任何班次里时是今天
     */
    record CurrentShift(Long shiftId, String shiftCode, String shiftName, LocalDate productionDate,
                        OffsetDateTime now) {
    }

    // ---------- 班组 ----------

    /**
     * @param lines        限定的产线，空 = 所有产线
     * @param memberCount  今天在这个班组的人数（按排班规则现算）
     * @param members      今天的成员（列表里为空，取单条时才带）
     */
    record TeamView(long id, String code, String name, Long shiftId, String shiftCode, String shiftName,
                    String shiftColor, List<OperationRef> operations, List<Ref> lines, Long leaderId,
                    String leaderNo, String leaderName, int memberCount, List<EmployeeRef> members, DataStatus status,
                    List<String> missing, String remark, Map<String, Object> ext, int version, String updatedBy,
                    OffsetDateTime updatedAt) {
    }

    record CreateTeam(
            @NotBlank @Size(max = 32) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.team.codeInvalid}") String code,
            @Size(max = 100) String name,
            Long shiftId,
            @Size(max = 100) List<@NotNull Long> operationIds,
            @Size(max = 100) List<@NotNull Long> lineIds,
            Long leaderId,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    record UpdateTeam(
            @NotBlank @Size(max = 32) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.team.codeInvalid}") String code,
            @Size(max = 100) String name,
            Long shiftId,
            @Size(max = 100) List<@NotNull Long> operationIds,
            @Size(max = 100) List<@NotNull Long> lineIds,
            Long leaderId,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /**
     * 快速生成：同一组工序，每个班次建一个班组。编码 = 编码前缀-班次编码，名称 = 名称前缀 + 班次名称
     * （例如前缀"匀涂"+ 白班、夜班 → 匀涂白班、匀涂夜班）。
     */
    record GenerateTeams(
            @NotBlank @Size(max = 24) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.team.codeInvalid}") String codePrefix,
            @NotBlank @Size(max = 60) String namePrefix,
            @NotEmpty @Size(max = 10) List<@NotNull Long> shiftIds,
            @NotEmpty @Size(max = 100) List<@NotNull Long> operationIds,
            @Size(max = 100) List<@NotNull Long> lineIds,
            Boolean activate) {
    }

    record TeamFormOptions(List<ShiftView> shifts, List<OperationRef> operations, List<Ref> lines,
                           List<EmployeeRef> employees) {
    }

    // ---------- 人员 ----------

    enum EmployeeStatus { ACTIVE, LEFT }

    /** 资质状态：有效、快到期（在提醒天数内）、已过期、还没生效 */
    enum SkillState { VALID, EXPIRING, EXPIRED, NOT_STARTED }

    /** 今天在哪个班组是怎么来的：手工调整、轮换规则、固定班组 */
    enum TeamSource { ADJUST, ROTATION, FIXED }

    /**
     * @param teamId          固定班组（不轮班的人）
     * @param todayTeamId     今天在哪个班组（手工调整 > 轮换规则 > 固定班组）；为空 = 休息或没有排班
     * @param todaySource     今天的班组是怎么来的；为空 = 没有排班
     * @param rotationGroupId 所在的轮换组
     * @param expiredSkills   已过期的资质数
     * @param expiringSkills  快到期的资质数
     */
    record EmployeeView(long id, String employeeNo, String name, String badgeNo, Long departmentId,
                        String departmentName, String jobTitle, String phone, LocalDate hireDate,
                        EmployeeStatus status, Long teamId, String teamName, Long todayTeamId, String todayTeamName,
                        TeamSource todaySource, Long rotationGroupId, String rotationGroupName, Long userId,
                        String username, List<SkillView> skills, int expiredSkills, int expiringSkills,
                        String remark, Map<String, Object> ext, int version, String updatedBy,
                        OffsetDateTime updatedAt) {
    }

    record SkillView(long operationId, String operationCode, Map<String, String> operationNames, int level,
                     LocalDate validFrom, LocalDate validTo, String certificateNo, String remark, SkillState state) {
    }

    /** 等级不填 = 2 合格；有效期不填 = 长期有效 */
    record SkillInput(
            @NotNull Long operationId,
            @Min(1) @Max(4) Integer level,
            LocalDate validFrom,
            LocalDate validTo,
            @Size(max = 64) String certificateNo,
            @Size(max = 500) String remark) {
    }

    record CreateEmployee(
            @NotBlank @Size(max = 32) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.employee.noInvalid}") String employeeNo,
            @NotBlank @Size(max = 100) String name,
            @Size(max = 64) String badgeNo,
            Long departmentId,
            @Size(max = 64) String jobTitle,
            @Size(max = 32) String phone,
            LocalDate hireDate,
            EmployeeStatus status,
            Long teamId,
            Long userId,
            @Size(max = 200) List<@Valid @NotNull SkillInput> skills,
            @Size(max = 500) String remark,
            Map<String, Object> ext) {
    }

    record UpdateEmployee(
            @NotBlank @Size(max = 32) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.employee.noInvalid}") String employeeNo,
            @NotBlank @Size(max = 100) String name,
            @Size(max = 64) String badgeNo,
            Long departmentId,
            @Size(max = 64) String jobTitle,
            @Size(max = 32) String phone,
            LocalDate hireDate,
            EmployeeStatus status,
            Long teamId,
            Long userId,
            @Size(max = 200) List<@Valid @NotNull SkillInput> skills,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /** 批量修改的字段 */
    enum BatchField { DEPARTMENT, JOB_TITLE, TEAM, STATUS, ROTATION_GROUP }

    /** 批量修改：只改 fields 里列出的字段，值为空表示清空 */
    record BatchUpdateEmployees(
            @NotEmpty @Size(max = 2000) List<@NotNull Long> ids,
            @NotEmpty List<@NotNull BatchField> fields,
            Long departmentId,
            @Size(max = 64) String jobTitle,
            Long teamId,
            EmployeeStatus status,
            Long rotationGroupId) {
    }

    /** 给多个人加同一项资质（已有这道工序的资质就更新） */
    record AddSkills(@NotEmpty @Size(max = 2000) List<@NotNull Long> employeeIds, @NotNull @Valid SkillInput skill) {
    }

    /**
     * 从 Excel 粘贴的一行人员。按工号匹配：已有的更新，没有的新增；空着的格子对已有人员不做修改。
     * 部门填编码，班组填编码，岗位填名称或编码，账号填登录名，日期写 2026-01-31。
     */
    record ImportEmployeeRow(
            @Size(max = 200) String employeeNo,
            @Size(max = 200) String name,
            @Size(max = 200) String badgeNo,
            @Size(max = 200) String department,
            @Size(max = 200) String jobTitle,
            @Size(max = 200) String phone,
            @Size(max = 200) String hireDate,
            @Size(max = 200) String team,
            @Size(max = 200) String username,
            @Size(max = 500) String remark) {
    }

    record ImportEmployees(@NotEmpty @Size(max = 5000) List<@NotNull ImportEmployeeRow> rows) {
    }

    /** 有任何一行出错就整批不导入；errors 里每条前面带行号 */
    @Schema(name = "EmployeeImportResult")
    record ImportResult(int created, int updated, List<String> errors) {
    }

    record SkillRuleView(long operationId, String operationCode, Map<String, String> operationNames, int minLevel,
                         int remindDays) {
    }

    record SkillRuleInput(@NotNull Long operationId, @Min(1) @Max(4) Integer minLevel,
                          @Min(0) @Max(365) Integer remindDays) {
    }

    /** 工序的上岗资质要求整体保存 */
    record SaveSkillRules(@NotNull @Size(max = 500) List<@Valid @NotNull SkillRuleInput> rules) {
    }

    record EmployeeFormOptions(List<Ref> departments, List<Ref> teams, List<Ref> users, List<OperationRef> operations,
                               List<Ref> rotationGroups) {
    }

    // ---------- 轮班 ----------

    enum CycleUnit { DAY, WEEK }

    /**
     * @param steps   循环的每一步：班组；teamId 为空 = 休息
     * @param members 成员
     */
    record RotationGroupView(long id, String code, String name, CycleUnit cycleUnit, LocalDate startDate,
                             List<StepView> steps, List<EmployeeRef> members, String remark, int version) {
    }

    @Schema(name = "RotationStepView")
    record StepView(Long teamId, String teamCode, String teamName, String shiftColor) {
    }

    record CreateRotationGroup(
            @NotBlank @Size(max = 32) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.rotation.codeInvalid}") String code,
            @NotBlank @Size(max = 100) String name,
            @NotNull CycleUnit cycleUnit,
            @NotNull LocalDate startDate,
            @NotEmpty @Size(max = 60) List<Long> steps,
            @Size(max = 2000) List<@NotNull Long> memberIds,
            @Size(max = 500) String remark) {
    }

    record UpdateRotationGroup(
            @NotBlank @Size(max = 32) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.rotation.codeInvalid}") String code,
            @NotBlank @Size(max = 100) String name,
            @NotNull CycleUnit cycleUnit,
            @NotNull LocalDate startDate,
            @NotEmpty @Size(max = 60) List<Long> steps,
            @Size(max = 2000) List<@NotNull Long> memberIds,
            @Size(max = 500) String remark,
            @NotNull Integer version) {
    }

    /**
     * 排班表：一段日期里每个在职人员每天在哪个班组。
     *
     * @param days 日期（含首尾）
     * @param rows 每人一行
     */
    record Roster(List<LocalDate> days, List<RosterRow> rows, List<TeamChip> teams) {
    }

    /** 排班表里的班组（带班次和颜色），停用的不列 */
    record TeamChip(long id, String code, String name, Long shiftId, String shiftName, String shiftColor) {
    }

    /** cells 和 days 一一对应 */
    record RosterRow(long employeeId, String employeeNo, String name, Long rotationGroupId, String rotationGroupName,
                     Long fixedTeamId, List<RosterCell> cells) {
    }

    /**
     * @param teamId 为空 = 休息或没有排班（看 source：为空 = 没有排班；ADJUST / ROTATION = 休息）
     * @param remark 手工调整的说明
     */
    record RosterCell(Long teamId, TeamSource source, String remark) {
    }

    /**
     * 一格手工调整。restore 为真时删除手工调整，恢复按规则排；否则 teamId 为空 = 休息。
     */
    record AdjustInput(@NotNull Long employeeId, @NotNull LocalDate date, Long teamId, Boolean restore,
                       @Size(max = 200) String remark) {
    }

    record SaveAdjustments(@NotEmpty @Size(max = 20000) List<@Valid @NotNull AdjustInput> items) {
    }

    /** 从 Excel 粘贴的排班：工号、日期、班组编码（写"休息"或留空 = 休息） */
    record ImportAdjustRow(@Size(max = 200) String employeeNo, @Size(max = 200) String date,
                           @Size(max = 200) String team) {
    }

    record ImportAdjustments(@NotEmpty @Size(max = 20000) List<@NotNull ImportAdjustRow> rows) {
    }
}
