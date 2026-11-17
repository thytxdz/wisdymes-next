package com.wisdytech.mes.platform.role;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 角色接口的入参和出参。
 */
final class RoleDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private RoleDtos() {
    }

    /**
     * @param builtIn   内置角色（管理员）不能删除、停用、改权限
     * @param userCount 有多少个用户拥有这个角色（不含已删除的用户）
     */
    record RoleView(long id, String code, String name, boolean enabled, boolean builtIn, String remark,
                    Map<String, Object> ext, long userCount, int version, String updatedBy,
                    OffsetDateTime updatedAt) {
    }

    record CreateRole(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{platform.role.codeInvalid}") String code,
            @NotBlank @Size(max = 100) String name,
            @Size(max = 500) String remark,
            Map<String, Object> ext) {
    }

    record UpdateRole(
            @NotBlank @Size(max = 100) String name,
            @NotNull Boolean enabled,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /** 复制角色：新角色有同样的权限，但不复制用户。 */
    record CopyRole(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{platform.role.codeInvalid}") String code,
            @NotBlank @Size(max = 100) String name) {
    }

    /**
     * @param all         为真表示拥有全部权限（只有内置的管理员角色）
     * @param permissions 权限编码
     * @param version     角色的版本号，保存权限时带回来
     */
    record RolePermissionsView(boolean all, List<String> permissions, int version) {
    }

    record UpdateRolePermissions(@NotNull List<@NotBlank String> permissions, @NotNull Integer version) {
    }

    record RoleUserView(long userId, String username, String displayName, String orgUnitName, boolean enabled) {
    }

    record AddRoleUsers(@NotEmpty @Size(max = 1000) List<Long> userIds) {
    }
}
