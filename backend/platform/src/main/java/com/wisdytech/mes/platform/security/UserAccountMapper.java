package com.wisdytech.mes.platform.security;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
interface UserAccountMapper extends BaseMapper<UserAccount> {

    /** 用户通过角色获得的全部权限编码（SQL 见 mapper/platform/UserAccountMapper.xml）。 */
    List<String> selectPermissions(@Param("userId") long userId);

    /** 给用户分配角色（SQL 见 mapper/platform/UserAccountMapper.xml）。 */
    void insertUserRole(@Param("userId") long userId, @Param("roleCode") String roleCode);
}
