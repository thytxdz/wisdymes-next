package com.wisdytech.mes.platform.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.wisdytech.mes.platform.CurrentUser;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.OffsetDateTime;

/**
 * MyBatis-Plus 的全局设置：分页、乐观锁、审计字段自动填写。
 */
@Configuration(proxyBeanMethods = false)
class MybatisPlusConfig {

    /** 单页最多返回的行数，防止前端一次查出整张表。 */
    static final long MAX_PAGE_SIZE = 500;

    @Bean
    MybatisPlusInterceptor mybatisPlusInterceptor() {
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.POSTGRE_SQL);
        pagination.setMaxLimit(MAX_PAGE_SIZE);
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 乐观锁要放在分页前面
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        interceptor.addInnerInterceptor(pagination);
        return interceptor;
    }

    @Bean
    MetaObjectHandler auditFieldHandler() {
        return new MetaObjectHandler() {
            @Override
            public void insertFill(MetaObject meta) {
                OffsetDateTime now = OffsetDateTime.now();
                String user = CurrentUser.username();
                setFieldValByName("createdBy", user, meta);
                setFieldValByName("createdAt", now, meta);
                setFieldValByName("updatedBy", user, meta);
                setFieldValByName("updatedAt", now, meta);
            }

            @Override
            public void updateFill(MetaObject meta) {
                // 不能用 strictUpdateFill：它只填空值，而从数据库读出来的实体，修改人一定不是空的
                setFieldValByName("updatedBy", CurrentUser.username(), meta);
                setFieldValByName("updatedAt", OffsetDateTime.now(), meta);
            }
        };
    }
}
