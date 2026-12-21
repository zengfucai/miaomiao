package com.miaomiao.address.mapper;

import com.miaomiao.address.entity.UserAddress;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface UserAddressMapper {

    @Select("SELECT * FROM user_address WHERE user_id = #{userId} ORDER BY is_default DESC, updated_at DESC, id DESC")
    List<UserAddress> listByUser(Long userId);

    @Select("SELECT * FROM user_address WHERE id = #{id} AND user_id = #{userId}")
    UserAddress findOwned(@Param("id") Long id, @Param("userId") Long userId);

    @Select("SELECT * FROM user_address WHERE id = #{id}")
    UserAddress findById(Long id);

    @Select("SELECT COUNT(*) FROM user_address WHERE user_id = #{userId}")
    long countByUser(Long userId);

    @Insert("""
            INSERT INTO user_address(user_id, receiver_name, phone, province_code, province, city, district, detail, is_default)
            VALUES(#{userId}, #{receiverName}, #{phone}, #{provinceCode}, #{province}, #{city}, #{district}, #{detail}, #{isDefault})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(UserAddress address);

    @Update("""
            UPDATE user_address SET receiver_name = #{receiverName}, phone = #{phone}, province_code = #{provinceCode},
                   province = #{province}, city = #{city}, district = #{district}, detail = #{detail}, is_default = #{isDefault}
            WHERE id = #{id} AND user_id = #{userId}
            """)
    int update(UserAddress address);

    @Update("UPDATE user_address SET is_default = 0 WHERE user_id = #{userId} AND is_default = 1")
    int clearDefault(Long userId);

    @Update("UPDATE user_address SET is_default = 1 WHERE id = #{id} AND user_id = #{userId}")
    int markDefault(@Param("id") Long id, @Param("userId") Long userId);

    @Delete("DELETE FROM user_address WHERE id = #{id} AND user_id = #{userId}")
    int delete(@Param("id") Long id, @Param("userId") Long userId);
}