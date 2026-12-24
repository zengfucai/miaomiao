package com.miaomiao.shop.mapper;

import com.miaomiao.shop.entity.ShopStaff;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface ShopStaffMapper {

    @Insert("""
            INSERT INTO shop_staff(shop_id, user_id, role_id, extra_role_ids, title, status, invited_by, invited_at)
            VALUES(#{shopId}, #{userId}, #{roleId}, #{extraRoleIds}, #{title}, #{status}, #{invitedBy}, #{invitedAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ShopStaff staff);

    @Select("SELECT * FROM shop_staff WHERE shop_id = #{shopId} AND user_id = #{userId}")
    ShopStaff findByShopAndUser(@Param("shopId") Long shopId, @Param("userId") Long userId);

    @Select("SELECT * FROM shop_staff WHERE id = #{id}")
    ShopStaff findById(Long id);

    @Select("""
            SELECT ss.*, u.username, u.nickname, r.code AS role_code, r.name AS role_name,
                   (SELECT GROUP_CONCAT(r2.name ORDER BY r2.id SEPARATOR '、') FROM sys_role r2
                    WHERE r2.id = ss.role_id OR FIND_IN_SET(r2.id, IFNULL(ss.extra_role_ids, ''))) AS role_names
            FROM shop_staff ss
            JOIN sys_user u ON u.id = ss.user_id
            JOIN sys_role r ON r.id = ss.role_id
            WHERE ss.shop_id = #{shopId}
            ORDER BY FIELD(ss.status, 'INVITED', 'ACTIVE', 'EXPIRED', 'REJECTED', 'REMOVED'), ss.id
            """)
    List<ShopStaff> listByShop(Long shopId);

    @Update("""
            UPDATE shop_staff
            SET role_id = #{roleId}, extra_role_ids = #{extraRoleIds}, title = #{title}, status = #{status},
                invited_by = #{invitedBy}, invited_at = #{invitedAt}
            WHERE id = #{id}
            """)
    int update(ShopStaff staff);

    @Select("""
            SELECT COUNT(*) FROM shop_staff ss
            JOIN sys_role_permission rp ON (rp.role_id = ss.role_id OR FIND_IN_SET(rp.role_id, IFNULL(ss.extra_role_ids, '')))
            JOIN sys_permission p ON p.id = rp.permission_id
            WHERE ss.shop_id = #{shopId} AND ss.user_id = #{userId}
              AND ss.status = 'ACTIVE' AND p.code = #{permission}
            """)
    int countShopPermission(@Param("shopId") Long shopId,
                            @Param("userId") Long userId,
                            @Param("permission") String permission);

    /** 当前用户在各店铺的全部有效权限（含附加角色），用于工作台按权限集展示模块 */
    @Select("""
            SELECT DISTINCT ss.shop_id AS shopId, p.code AS code
            FROM shop_staff ss
            JOIN sys_role_permission rp ON (rp.role_id = ss.role_id OR FIND_IN_SET(rp.role_id, IFNULL(ss.extra_role_ids, '')))
            JOIN sys_permission p ON p.id = rp.permission_id
            WHERE ss.user_id = #{userId} AND ss.status = 'ACTIVE'
            """)
    java.util.List<java.util.Map<String, Object>> listPermissionCodesByUser(@Param("userId") Long userId);

    @Select("""
            SELECT ss.*, s.shop_name, u.username, u.nickname, r.code AS role_code, r.name AS role_name,
                   (SELECT GROUP_CONCAT(r2.name ORDER BY r2.id SEPARATOR '、') FROM sys_role r2
                    WHERE r2.id = ss.role_id OR FIND_IN_SET(r2.id, IFNULL(ss.extra_role_ids, ''))) AS role_names
            FROM shop_staff ss
            JOIN shop s ON s.id = ss.shop_id
            JOIN sys_user u ON u.id = ss.user_id
            JOIN sys_role r ON r.id = ss.role_id
            WHERE ss.user_id = #{userId} AND ss.status IN ('INVITED', 'EXPIRED', 'REJECTED')
            ORDER BY FIELD(ss.status, 'INVITED', 'EXPIRED', 'REJECTED'), ss.id DESC
            """)
    List<ShopStaff> listInvitationsByUser(Long userId);

    @Update("""
            UPDATE shop_staff SET status = 'EXPIRED'
            WHERE user_id = #{userId} AND status = 'INVITED'
              AND COALESCE(invited_at, created_at) < DATE_SUB(NOW(), INTERVAL 7 DAY)
            """)
    int expireInvitations(Long userId);

    @Update("""
            UPDATE shop_staff SET status = 'EXPIRED'
            WHERE shop_id = #{shopId} AND status = 'INVITED'
              AND COALESCE(invited_at, created_at) < DATE_SUB(NOW(), INTERVAL 7 DAY)
            """)
    int expireInvitationsByShop(Long shopId);

    @Select("SELECT COUNT(*) FROM shop_staff WHERE user_id = #{userId} AND status = 'ACTIVE'")
    int countActiveByUser(Long userId);
}
