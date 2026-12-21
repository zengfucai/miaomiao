package com.miaomiao.audit.mapper;

import com.miaomiao.audit.entity.AuditLog;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface AuditLogMapper {

    @Insert("""
            INSERT INTO audit_log(operator_id, operator_name, action, target_type, target_id, detail, ip)
            VALUES(#{operatorId}, #{operatorName}, #{action}, #{targetType}, #{targetId}, #{detail}, #{ip})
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
}