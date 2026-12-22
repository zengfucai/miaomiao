package com.miaomiao.user.mapper;

import com.miaomiao.user.entity.SysPermission;
import com.miaomiao.user.entity.SysRole;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface RoleMapper {

    @Select("SELECT * FROM sys_role ORDER BY FIELD(scope, 'PLATFORM', 'SHOP', 'MEMBER'), id")
    List<SysRole> findAll();

    @Select("SELECT * FROM sys_role WHERE code = #{code}")
    SysRole findByCode(String code);

    @Select("SELECT * FROM sys_role WHERE id = #{id}")
    SysRole findById(Long id);

    @Select("SELECT * FROM sys_role WHERE scope = #{scope} ORDER BY id")
    List<SysRole> findByScope(String scope);

    @Select("""
            SELECT r.* FROM sys_role r
            JOIN sys_user_role ur ON ur.role_id = r.id
            WHERE ur.user_id = #{userId}
            ORDER BY r.id
            """)
    List<SysRole> findUserRoles(Long userId);

    @Insert("""
            INSERT IGNORE INTO sys_user_role(user_id, role_id, scope_type, scope_id)
            VALUES(#{userId}, #{roleId}, #{scopeType}, 0)
            """)
    int insertUserRole(@Param("userId") Long userId,
                       @Param("roleId") Long roleId,
                       @Param("scopeType") String scopeType);

    @Delete("DELETE FROM sys_user_role WHERE user_id = #{userId} AND scope_type = #{scopeType}")
    int deleteUserRoles(@Param("userId") Long userId, @Param("scopeType") String scopeType);

    @Select("""
            SELECT COUNT(*) FROM sys_user_role ur
            JOIN sys_role r ON r.id = ur.role_id
            WHERE ur.user_id = #{userId} AND r.code = #{roleCode}
            """)
    int countUserRole(@Param("userId") Long userId, @Param("roleCode") String roleCode);

    @Select("""
            SELECT COUNT(*) FROM sys_user_role ur
            JOIN sys_role r ON r.id = ur.role_id
            WHERE r.code = #{roleCode}
            """)
    int countUsersByRoleCode(String roleCode);

    @Select("SELECT * FROM sys_permission ORDER BY scope, module, id")
    List<SysPermission> findAllPermissions();

    @Select("""
            SELECT DISTINCT p.code FROM sys_user_role ur
            JOIN sys_role r ON r.id = ur.role_id AND r.scope = 'PLATFORM'
            JOIN sys_role_permission rp ON rp.role_id = r.id
            JOIN sys_permission p ON p.id = rp.permission_id
            WHERE ur.user_id = #{userId}
            """)
    List<String> findPlatformPermissionCodes(Long userId);

    @Select("""
            SELECT DISTINCT p.code FROM shop_staff ss
            JOIN sys_role_permission rp ON (rp.role_id = ss.role_id OR FIND_IN_SET(rp.role_id, IFNULL(ss.extra_role_ids, '')))
            JOIN sys_permission p ON p.id = rp.permission_id
            WHERE ss.user_id = #{userId} AND ss.status = 'ACTIVE'
            """)
    List<String> findShopPermissionCodes(Long userId);

    @Select("SELECT permission_id FROM sys_role_permission WHERE role_id = #{roleId}")
    List<Long> findPermissionIdsByRoleId(Long roleId);

    @Delete("DELETE FROM sys_role_permission WHERE role_id = #{roleId}")
    int deleteRolePermissions(Long roleId);

    @Insert("INSERT IGNORE INTO sys_role_permission(role_id, permission_id) VALUES(#{roleId}, #{permissionId})")
    int insertRolePermission(@Param("roleId") Long roleId, @Param("permissionId") Long permissionId);

    @Select("SELECT id FROM sys_permission WHERE code = #{code}")
    Long findPermissionIdByCode(String code);
}