package com.wisdytech.mes.platform;

/**
 * 审计日志：记录谁在什么时候对什么数据做了什么。
 * <p>
 * 在业务方法里调用，和业务数据写在同一个事务里：业务回滚，日志也一起回滚。
 * 日志只能新增，数据库层面禁止修改和删除。
 */
public interface AuditLog {

    String CREATE = "CREATE";
    String UPDATE = "UPDATE";
    String DELETE = "DELETE";
    String IMPORT = "IMPORT";
    String LOGIN = "LOGIN";
    String LOGIN_FAILED = "LOGIN_FAILED";
    String CHANGE_PASSWORD = "CHANGE_PASSWORD";

    /**
     * @param entityType 数据类型，格式为 {@code 模块.对象}，例如 {@code masterdata.material}
     * @param entityId   数据的主键，没有时传 null
     * @param action     动作，用本接口里的常量
     * @param summary    一句话摘要，例如物料编码，方便在日志列表里查找
     * @param detail     变更明细，会存成 JSON，例如 {@code Map.of("before", 旧值, "after", 新值)}
     */
    void record(String entityType, Object entityId, String action, String summary, Object detail);
}
