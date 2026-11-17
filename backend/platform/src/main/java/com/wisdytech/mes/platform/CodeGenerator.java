package com.wisdytech.mes.platform;

/**
 * 按编码规则取号。取号在数据库里原子完成：多个实例、多个人同时取号也不会拿到同一个号；
 * 流水号用完（超过位数）时抛出错误，不会悄悄变长。
 * <p>
 * 取号不随业务事务回滚：业务失败时这个号就作废了（编号可能不连续，但绝不重复）。
 */
public interface CodeGenerator {

    String next(String ruleCode);
}
