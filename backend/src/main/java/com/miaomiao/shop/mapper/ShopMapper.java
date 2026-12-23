package com.miaomiao.shop.mapper;

import com.miaomiao.shop.entity.Shop;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface ShopMapper {

    @Insert("""
            INSERT INTO shop(merchant_id, shop_name, logo_url, banner_url, announcement, description,
                             shop_type, status, auto_review_enabled, observation_started_at, violation_count)
            VALUES(#{merchantId}, #{shopName}, #{logoUrl}, #{bannerUrl}, #{announcement}, #{description},
                   #{shopType}, #{status}, COALESCE(#{autoReviewEnabled}, 0), #{observationStartedAt},
                   COALESCE(#{violationCount}, 0))
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Shop shop);

    @Select("SELECT s.*, m.merchant_name FROM shop s JOIN merchant m ON m.id = s.merchant_id WHERE s.id = #{id}")
    Shop findById(Long id);

    @Select("SELECT * FROM shop WHERE shop_name = #{shopName} ORDER BY id LIMIT 1")
    Shop findByShopName(@Param("shopName") String shopName);

    @Select("SELECT * FROM shop WHERE merchant_id = #{merchantId} AND shop_name = #{shopName} ORDER BY id LIMIT 1")
    Shop findByMerchantAndName(@Param("merchantId") Long merchantId, @Param("shopName") String shopName);

    @Select("""
            SELECT s.*, m.merchant_name
            FROM shop s JOIN merchant m ON m.id = s.merchant_id
            WHERE s.merchant_id = #{merchantId}
            ORDER BY s.id DESC
            """)
    List<Shop> findByMerchantId(Long merchantId);

    @Select("""
            SELECT s.*, m.merchant_name
            FROM shop s
            JOIN merchant m ON m.id = s.merchant_id
            JOIN shop_staff ss ON ss.shop_id = s.id
            WHERE ss.user_id = #{userId} AND ss.status = 'ACTIVE'
            ORDER BY s.id DESC
            """)
    List<Shop> findByStaffUserId(Long userId);

    @Update("""
            UPDATE shop
            SET shop_name = #{shopName}, logo_url = #{logoUrl}, banner_url = #{bannerUrl},
                announcement = #{announcement}, description = #{description}
            WHERE id = #{id}
            """)
    int updateInfo(Shop shop);

    @Update("""
            UPDATE shop
            SET status = #{status}, reject_reason = #{rejectReason},
                reviewed_by = #{reviewedBy}, reviewed_at = NOW()
            WHERE id = #{id}
            """)
    int review(@Param("id") Long id,
               @Param("status") String status,
               @Param("rejectReason") String rejectReason,
               @Param("reviewedBy") Long reviewedBy);

    @Update("UPDATE shop SET status = #{status} WHERE id = #{id}")
    int updateStatus(@Param("id") Long id, @Param("status") String status);

    @Select("""
            <script>
            SELECT s.*, m.merchant_name
            FROM shop s JOIN merchant m ON m.id = s.merchant_id
            <where>
                <if test="status != null and status != ''"> AND s.status = #{status} </if>
                <if test="keyword != null and keyword != ''"> AND s.shop_name LIKE CONCAT('%', #{keyword}, '%') </if>
            </where>
            ORDER BY s.id DESC
            LIMIT #{offset}, #{limit}
            </script>
            """)
    List<Shop> search(@Param("status") String status,
                      @Param("keyword") String keyword,
                      @Param("offset") int offset,
                      @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM shop
            <where>
                <if test="status != null and status != ''"> AND status = #{status} </if>
                <if test="keyword != null and keyword != ''"> AND shop_name LIKE CONCAT('%', #{keyword}, '%') </if>
            </where>
            </script>
            """)
    long countSearch(@Param("status") String status, @Param("keyword") String keyword);

    @Select("SELECT COUNT(*) FROM shop")
    long countAll();

    @Select("SELECT COUNT(*) FROM shop WHERE status = #{status}")
    long countByStatus(String status);
}