package com.miaomiao.user.mapper;

import com.miaomiao.user.entity.SysLoginLog;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface LoginLogMapper {

    @Insert("""
            INSERT INTO sys_login_log(user_id, username, ip, user_agent, success, fail_reason)
            VALUES(#{userId}, #{username}, #{ip}, #{userAgent}, #{success}, #{failReason})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(SysLoginLog log);

    @Select("SELECT * FROM sys_login_log WHERE user_id = #{userId} ORDER BY id DESC LIMIT #{limit}")
    List<SysLoginLog> findByUserId(@org.apache.ibatis.annotations.Param("userId") Long userId,
                                   @org.apache.ibatis.annotations.Param("limit") int limit);

    @Select("SELECT * FROM sys_login_log ORDER BY id DESC LIMIT 100")
    List<SysLoginLog> findRecent();
}