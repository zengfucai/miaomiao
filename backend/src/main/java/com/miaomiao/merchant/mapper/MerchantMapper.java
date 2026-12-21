package com.miaomiao.merchant.mapper;

import com.miaomiao.merchant.entity.Merchant;
import org.apache.ibatis.annotations.*;

@Mapper
public interface MerchantMapper {

    @Insert("""
            INSERT INTO merchant(user_id, merchant_name, merchant_type, contact_name, contact_phone,
                                 license_no, license_image, description, status)
            VALUES(#{userId}, #{merchantName}, #{merchantType}, #{contactName}, #{contactPhone},
                   #{licenseNo}, #{licenseImage}, #{description}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Merchant merchant);

    @Select("SELECT * FROM merchant WHERE id = #{id}")
    Merchant findById(Long id);

    @Select("SELECT * FROM merchant WHERE user_id = #{userId} LIMIT 1")
    Merchant findByUserId(Long userId);

    @Update("UPDATE merchant SET status = #{status} WHERE id = #{id}")
    int updateStatus(@Param("id") Long id, @Param("status") String status);

    @Select("SELECT COUNT(*) FROM merchant")
    long countAll();

    @Select("SELECT COUNT(*) FROM merchant WHERE status = #{status}")
    long countByStatus(String status);
}