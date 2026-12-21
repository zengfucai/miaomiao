package com.miaomiao.user.mapper;

import com.miaomiao.user.entity.SysUser;
import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

@Mapper
public interface UserMapper {

    @Select("SELECT * FROM sys_user WHERE username = #{username} LIMIT 1")
    SysUser findByUsername(String username);

    @Select("SELECT * FROM sys_user WHERE id = #{id}")
    SysUser findById(Long id);

    @Insert("""
            INSERT INTO sys_user(username, password, nickname, phone, email, status)
            VALUES(#{username}, #{password}, #{nickname}, #{phone}, #{email}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(SysUser user);

    @Update("""
            UPDATE sys_user
            SET nickname = #{nickname}, phone = #{phone}, email = #{email}
            WHERE id = #{id}
            """)
    int updateProfile(SysUser user);

    @Update("UPDATE sys_user SET password = #{password} WHERE id = #{id}")
    int updatePassword(@Param("id") Long id, @Param("password") String password);

    @Update("UPDATE sys_user SET status = #{status} WHERE id = #{id}")
    int updateStatus(@Param("id") Long id, @Param("status") String status);

    @Select("""
            <script>
            SELECT * FROM sys_user
            <where>
                <if test="keyword != null and keyword != ''">
                    (username LIKE CONCAT('%', #{keyword}, '%')
                     OR nickname LIKE CONCAT('%', #{keyword}, '%')
                     OR phone LIKE CONCAT('%', #{keyword}, '%'))
                </if>
                <if test="status != null and status != ''">
                    AND status = #{status}
                </if>
            </where>
            ORDER BY id DESC
            LIMIT #{offset}, #{limit}
            </script>
            """)
    List<SysUser> search(@Param("keyword") String keyword,
                         @Param("status") String status,
                         @Param("offset") int offset,
                         @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM sys_user
            <where>
                <if test="keyword != null and keyword != ''">
                    (username LIKE CONCAT('%', #{keyword}, '%')
                     OR nickname LIKE CONCAT('%', #{keyword}, '%')
                     OR phone LIKE CONCAT('%', #{keyword}, '%'))
                </if>
                <if test="status != null and status != ''">
                    AND status = #{status}
                </if>
            </where>
            </script>
            """)
    long countSearch(@Param("keyword") String keyword, @Param("status") String status);

    @Select("SELECT COUNT(*) FROM sys_user")
    long countAll();

    @Select("SELECT COUNT(*) FROM sys_user WHERE status = #{status}")
    long countByStatus(String status);

    @Select("SELECT DATE(created_at) AS day, COUNT(*) AS cnt FROM sys_user GROUP BY DATE(created_at) ORDER BY day DESC LIMIT 7")
    List<Map<String, Object>> countRecentRegister();
}