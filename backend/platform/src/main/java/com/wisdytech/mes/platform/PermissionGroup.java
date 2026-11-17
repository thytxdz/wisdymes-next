package com.wisdytech.mes.platform;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 一个业务对象的权限。每个模块把自己的权限声明成 Spring Bean，平台据此给管理员授权、生成角色配置界面。
 * <p>
 * 权限编码格式为 {@code 模块.对象.动作}，例如 {@code masterdata.material.read}。
 * 标准动作有 6 个（见下面的常量），对象只声明自己用得到的；审批、下发这类特殊动作由对象自己加，
 * 每个特殊动作都是独立的权限，不同对象之间不共用。
 * <p>
 * 界面上的名称用翻译键，写在声明这个对象的模块的 messages 文件里：
 * <ul>
 *   <li>模块：{@code permission.module.<模块>}，例如 {@code permission.module.masterdata}</li>
 *   <li>对象：{@code permission.group.<模块.对象>}，例如 {@code permission.group.masterdata.material}</li>
 *   <li>特殊动作：{@code permission.action.<模块.对象.动作>}；标准动作的名称由平台统一提供</li>
 * </ul>
 * 声明了却没写名称，{@code PermissionCatalogApiTests} 会失败。
 *
 * @param code    {@code 模块.对象}，例如 {@code masterdata.material}
 * @param actions 动作，标准动作在前，特殊动作在后，界面按这个顺序显示
 */
public record PermissionGroup(String code, List<String> actions) {

    /** 查看：打开页面、查询数据。 */
    public static final String READ = "read";
    /** 新增。 */
    public static final String CREATE = "create";
    /** 编辑：修改已有的数据。 */
    public static final String EDIT = "edit";
    /** 删除。 */
    public static final String DELETE = "delete";
    /** 导出。 */
    public static final String EXPORT = "export";
    /** 导入。 */
    public static final String IMPORT = "import";
    /** 标准动作，按界面上的显示顺序排列。 */
    public static final List<String> STANDARD_ACTIONS = List.of(READ, CREATE, EDIT, DELETE, EXPORT, IMPORT);

    private static final Pattern CODE = Pattern.compile("^[a-z][a-z0-9]*\\.[a-z][a-zA-Z0-9]*$");
    private static final Pattern ACTION = Pattern.compile("^[a-z][a-zA-Z0-9]*$");

    public PermissionGroup {
        if (!CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("权限对象编码必须是 模块.对象 格式：" + code);
        }
        if (actions.isEmpty() || actions.stream().anyMatch(a -> !ACTION.matcher(a).matches())) {
            throw new IllegalArgumentException("权限动作不合法：" + code + " " + actions);
        }
        actions = List.copyOf(actions);
    }

    /** 模块编码，例如 {@code masterdata}。 */
    public String module() {
        return code.substring(0, code.indexOf('.'));
    }

    /** 完整的权限编码，例如 {@code masterdata.material.read}。 */
    public String permission(String action) {
        return code + "." + action;
    }

    public List<String> permissions() {
        return actions.stream().map(this::permission).toList();
    }
}
