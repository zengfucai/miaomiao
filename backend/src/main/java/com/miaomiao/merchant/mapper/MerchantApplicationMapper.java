package com.miaomiao.merchant.mapper;

import com.miaomiao.merchant.entity.MerchantApplication;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface MerchantApplicationMapper {

    @Insert("""
            INSERT INTO merchant_application(
                user_id, merchant_name, merchant_type, contact_name, contact_phone,
                license_no, license_image, description, shop_name, shop_logo, status)
            VALUES(
                #{userId}, #{merchantName}, #{merchantType}, #{contactName}, #{contactPhone},
                #{licenseNo}, #{licenseImage}, #{description}, #{shopName}, #{shopLogo}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(MerchantApplication application);

    @Select("SELECT * FROM merchant_application WHERE id = #{id}")
    MerchantApplication findById(Long id);

    @Select("SELECT * FROM merchant_application WHERE user_id = #{userId} ORDER BY id DESC")
    List<MerchantApplication> findByUserId(Long userId);

    @Select("""
            <script>
            SELECT ma.*, u.username AS applicant_username
            FROM merchant_application ma
            JOIN sys_user u ON u.id = ma.user_id
            <where>
                <if test="status != null and status != ''"> AND ma.status = #{status} </if>
            </where>
            ORDER BY ma.id DESC
            LIMIT #{offset}, #{limit}
            </script>
            """)
    List<MerchantApplication> search(@Param("status") String status,
                                     @Param("offset") int offset,
                                     @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM merchant_application
            <where>
                <if test="status != null and status != ''"> AND status = #{status} </if>
            </where>
            </script>
            """)
    long countSearch(@Param("status") String status);

    @Update("""
            UPDATE merchant_application
            SET status = #{status}, reject_reason = #{rejectReason},
                reviewed_by = #{reviewedBy}, reviewed_at = NOW()
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int review(@Param("id") Long id,
               @Param("status") String status,
               @Param("rejectReason") String rejectReason,
               @Param("reviewedBy") Long reviewedBy);

    @Select("SELECT COUNT(*) FROM merchant_application WHERE status = #{status}")
    long countByStatus(String status);
}