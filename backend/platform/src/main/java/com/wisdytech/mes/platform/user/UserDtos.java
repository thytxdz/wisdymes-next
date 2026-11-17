package com.wisdytech.mes.platform.user;

import com.wisdytech.mes.platform.role.RoleAssignments.RoleRef;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 用户接口的入参和出参。密码不会出现在任何返回结果里。
 */
final class UserDtos {

    /** 用户名：小写字母、数字、点、横线、下划线，2 到 64 位（输入大写会自动转成小写） */
    static final String USERNAME_PATTERN = "^[A-Za-z0-9._-]{2,64}$";

    private UserDtos() {
    }

    /**
     * @param orgUnitName 所属组织的名称；没有所属组织时为 null
     * @param lockedUntil 连续输错密码被锁定到什么时候；没有锁定时为 null
     */
    record UserView(long id, String username, String displayName, Long orgUnitId, String orgUnitName,
                    String email, String phone, boolean enabled, OffsetDateTime lockedUntil,
                    boolean mustChangePassword, List<RoleRef> roles, String remark, Map<String, Object> ext,
                    int version, String updatedBy, OffsetDateTime updatedAt) {
    }

    /**
     * @param keyword     按用户名或姓名模糊查找
     * @param orgUnitId   所属组织（包括它的下级组织）
     * @param unassigned  为真时只查没有所属组织的用户
     * @param roleId      拥有这个角色的用户
     */
    record UserSearch(String keyword, Long orgUnitId, Boolean unassigned, Boolean enabled, Long roleId,
                      @Min(1) Integer page, @Min(1) @Max(500) Integer size) {
        UserSearch {
            page = page == null ? 1 : page;
            size = size == null ? 20 : size;
        }
    }

    /**
     * @param password 初始密码。按"登录与安全设置"，用户第一次登录时可能要求先改成自己的密码
     */
    record CreateUser(
            @NotBlank @Pattern(regexp = USERNAME_PATTERN, message = "{platform.user.usernameInvalid}") String username,
            @NotBlank @Size(max = 100) String displayName,
            @NotBlank @Size(max = 64) String password,
            Long orgUnitId,
            @Email @Size(max = 200) String email,
            @Size(max = 50) String phone,
            List<Long> roleIds,
            @Size(max = 500) String remark,
            Map<String, Object> ext) {
    }

    record UpdateUser(
            @NotBlank @Size(max = 100) String displayName,
            Long orgUnitId,
            @Email @Size(max = 200) String email,
            @Size(max = 50) String phone,
            @NotNull List<Long> roleIds,
            @NotNull Boolean enabled,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    record ResetPassword(@NotBlank @Size(max = 64) String password) {
    }
}
