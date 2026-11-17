package com.wisdytech.mes.platform.data;

import com.wisdytech.mes.platform.BusinessException;

/**
 * 主数据和业务字典值的状态（2026-11-16 决策）。用状态代替"删除前检查有没有被引用"：
 * <ul>
 *   <li>{@link #DRAFT 草稿}：刚建好，其他地方选不到它，可以随便改（包括编码），可以删除；</li>
 *   <li>{@link #ACTIVE 启用}：可以被引用；不能删除，只能停用；编码不能再改；</li>
 *   <li>{@link #INACTIVE 停用}：新数据选不到它，已经引用它的历史数据照常显示；可以重新启用。</li>
 * </ul>
 * 只有启用状态才可能被引用过，所以"只有草稿能删除"就保证了不会删掉被引用的数据，
 * 不需要每个引用方都提供"是否被使用"的检查（下层模块本来也不应该知道谁在引用它）。
 * <p>
 * 数据库里存枚举名（{@code varchar(16)}），界面名称的翻译键是 {@code platform.status.<枚举名>}。
 */
public enum DataStatus {

    DRAFT,
    ACTIVE,
    INACTIVE;

    /** 只有启用的数据才能被新数据引用（下拉选择、扫码校验）。 */
    public boolean isReferenceable() {
        return this == ACTIVE;
    }

    /** 新建时的状态："保存并启用"直接启用，否则是草稿。 */
    public static DataStatus initial(Boolean activate) {
        return Boolean.TRUE.equals(activate) ? ACTIVE : DRAFT;
    }

    /** 只有草稿能删除，否则抛出 409。 */
    public void checkDeletable() {
        if (this != DRAFT) {
            throw BusinessException.conflict("platform.status.deleteNotDraft");
        }
    }

    /** 只有草稿能改编码。 */
    public void checkCodeChangeable() {
        if (this != DRAFT) {
            throw new BusinessException("platform.status.codeLocked");
        }
    }

    /** 启用：草稿或停用都可以启用，已经启用的再启用不报错。 */
    public DataStatus activate() {
        return ACTIVE;
    }

    /** 停用：只有启用的能停用；草稿没被引用过，不需要停用，直接删除即可。 */
    public DataStatus deactivate() {
        if (this == DRAFT) {
            throw new BusinessException("platform.status.deactivateDraft");
        }
        return INACTIVE;
    }
}
