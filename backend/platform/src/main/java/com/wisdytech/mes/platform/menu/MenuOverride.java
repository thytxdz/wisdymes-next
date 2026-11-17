package com.wisdytech.mes.platform.menu;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.util.Map;

/**
 * 客户对一个菜单（或菜单分组）的定制，对应表 {@code platform.menu_override}。没改过的菜单没有记录。
 */
@TableName(value = "platform.menu_override", autoResultMap = true)
class MenuOverride extends AuditableEntity {

    /** 代码里声明的菜单编码，例如 masterdata.material；分组的编码例如 system */
    private String menuKey;
    /** 改过的名称，按语言保存，例如 {"zh-CN":"工单管理"}；没改的语言不出现 */
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> titles;
    private Boolean hidden;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer sortOrder;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String parentKey;
    @Version
    private Integer version;

    String getMenuKey() {
        return menuKey;
    }

    void setMenuKey(String menuKey) {
        this.menuKey = menuKey;
    }

    Map<String, Object> getTitles() {
        return titles;
    }

    void setTitles(Map<String, Object> titles) {
        this.titles = titles;
    }

    Boolean getHidden() {
        return hidden;
    }

    void setHidden(Boolean hidden) {
        this.hidden = hidden;
    }

    Integer getSortOrder() {
        return sortOrder;
    }

    void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    String getParentKey() {
        return parentKey;
    }

    void setParentKey(String parentKey) {
        this.parentKey = parentKey;
    }

    Integer getVersion() {
        return version;
    }

    void setVersion(Integer version) {
        this.version = version;
    }
}
