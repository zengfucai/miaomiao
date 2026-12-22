package com.miaomiao.audit.mapper;

import com.miaomiao.audit.entity.AuditLog;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface AuditLogMapper {

    @Insert("""
            INSERT INTO audit_log(operator_id, operator_name, action, target_type, target_id, detail,
                                  before_value, after_value, ip)
            VALUES(#{operatorId}, #{operatorName}, #{action}, #{targetType}, #{targetId}, #{detail},
                   #{beforeValue}, #{afterValue}, #{ip})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(AuditLog log);

    @Select("""
            <script>
            SELECT * FROM audit_log
            <where>
                <if test="action != null and action != ''"> AND action = #{action} </if>
                <if test="operatorId != null"> AND operator_id = #{operatorId} </if>
            </where>
            ORDER BY id DESC
            LIMIT #{offset}, #{limit}
            </script>
            """)
    List<AuditLog> search(@Param("action") String action,
                          @Param("operatorId") Long operatorId,
                          @Param("offset") int offset,
                          @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM audit_log
            <where>
                <if test="action != null and action != ''"> AND action = #{action} </if>
                <if test="operatorId != null"> AND operator_id = #{operatorId} </if>
            </where>
            </script>
            """)
    long countSearch(@Param("action") String action, @Param("operatorId") Long operatorId);

    @Select("""
            SELECT action, COUNT(*) AS count
            FROM audit_log
            WHERE created_at >= #{since}
              AND action IN ('ORDER_FORCE_REFUND', 'WALLET_ADJUST', 'USER_STATUS_UPDATE',
                             'USER_ROLE_ASSIGN', 'ROLE_PERMISSION_UPDATE', 'PRODUCT_FREEZE',
                             'RECHARGE_APPROVE', 'RECHARGE_REJECT')
            GROUP BY action
            ORDER BY count DESC
            """)
    List<java.util.Map<String, Object>> riskCounts(@Param("since") java.time.LocalDateTime since);
}