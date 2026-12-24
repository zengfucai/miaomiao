package com.miaomiao.product.mapper;


import com.miaomiao.product.entity.ProductReviewRecord;
import com.miaomiao.product.entity.ProductSku;
import com.miaomiao.product.entity.ProductSpu;
import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.util.List;

@Mapper
public interface ProductMapper {

    // ---------------- SPU ----------------

    @Select("SELECT * FROM product_spu WHERE id = #{id}")
    ProductSpu findSpuById(Long id);

    /** 状态由 JdbcTemplate 更新后使用，绕过 MyBatis 会话缓存，避免读到冻结前状态 */
    @Select("SELECT * FROM product_spu WHERE id = #{id}")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    ProductSpu findSpuByIdFresh(Long id);

    @Select("SELECT name FROM product_category WHERE id = #{id}")
    String findCategoryName(Long id);

    @Select("""
            <script>
            SELECT s.*, c.name AS category_name, b.name AS brand_name, sh.shop_name AS shop_name
            FROM product_spu s
            LEFT JOIN product_category c ON c.id = s.category_id
            LEFT JOIN product_brand b ON b.id = s.brand_id
            LEFT JOIN shop sh ON sh.id = s.shop_id
            WHERE 1 = 1
            <if test="shopId != null"> AND s.shop_id = #{shopId}</if>
            <choose>
              <when test="status == 'PENDING_REVIEW'">
                AND (s.status = 'PENDING_REVIEW'
                  OR EXISTS (SELECT 1 FROM product_revision r WHERE r.spu_id = s.id AND r.status = 'PENDING'))
              </when>
              <when test="status == 'REVISION_PENDING'">
                AND EXISTS (SELECT 1 FROM product_revision r WHERE r.spu_id = s.id AND r.status = 'PENDING')
              </when>
              <when test="status != null and status != ''"> AND s.status = #{status}</when>
            </choose>
            <if test="keyword != null and keyword != ''"> AND s.name LIKE CONCAT('%', #{keyword}, '%')</if>
            ORDER BY s.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<ProductSpu> searchSpus(@Param("shopId") Long shopId,
                                @Param("status") String status,
                                @Param("keyword") String keyword,
                                @Param("offset") int offset,
                                @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM product_spu s WHERE 1 = 1
            <if test="shopId != null"> AND s.shop_id = #{shopId}</if>
            <choose>
              <when test="status == 'PENDING_REVIEW'">
                AND (s.status = 'PENDING_REVIEW'
                  OR EXISTS (SELECT 1 FROM product_revision r WHERE r.spu_id = s.id AND r.status = 'PENDING'))
              </when>
              <when test="status == 'REVISION_PENDING'">
                AND EXISTS (SELECT 1 FROM product_revision r WHERE r.spu_id = s.id AND r.status = 'PENDING')
              </when>
              <when test="status != null and status != ''"> AND s.status = #{status}</when>
            </choose>
            <if test="keyword != null and keyword != ''"> AND s.name LIKE CONCAT('%', #{keyword}, '%')</if>
            </script>
            """)
    long countSpus(@Param("shopId") Long shopId,
                   @Param("status") String status,
                   @Param("keyword") String keyword);

    @Select("SELECT COUNT(*) FROM product_spu WHERE shop_id = #{shopId} AND approved = 1 AND status IN ('APPROVED', 'ON_SALE', 'OFF_SALE')")
    int countApprovedByShop(Long shopId);

    @Select("SELECT COUNT(*) FROM product_spu WHERE shop_id = #{shopId} AND approved = 1 AND product_type = 'VIRTUAL' AND status IN ('APPROVED', 'ON_SALE', 'OFF_SALE')")
    int countApprovedVirtualByShop(Long shopId);

    @Select("SELECT COUNT(*) FROM product_spu WHERE shop_id = #{shopId} AND status IN ('REJECTED', 'FROZEN') AND updated_at >= DATE_SUB(NOW(), INTERVAL 30 DAY)")
    int countRecentRiskByShop(Long shopId);

    @Select("SELECT * FROM product_review_record WHERE spu_id = #{spuId} AND action = 'AUTO_APPROVE' ORDER BY id DESC LIMIT 1")
    ProductReviewRecord findLatestAutoApprove(Long spuId);

    @Insert("""
            INSERT INTO product_spu(shop_id, merchant_id, category_id, brand_id, name, subtitle, main_image, images,
                                    description, product_type, spec_defs, virtual_delivery_type, auto_delivery,
                                    virtual_file_url, membership_days, freight_template_id, weight_grams, length_mm, width_mm, height_mm,
                                    ship_address, status, approved, created_by)
            VALUES(#{shopId}, #{merchantId}, #{categoryId}, #{brandId}, #{name}, #{subtitle}, #{mainImage}, #{images},
                   #{description}, #{productType}, #{specDefs}, #{virtualDeliveryType}, #{autoDelivery},
                   #{virtualFileUrl}, #{membershipDays}, #{freightTemplateId}, #{weightGrams}, #{lengthMm}, #{widthMm}, #{heightMm},
                   #{shipAddress}, #{status}, #{approved}, #{createdBy})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertSpu(ProductSpu spu);

    @Update("""
            UPDATE product_spu SET
                category_id = #{categoryId}, brand_id = #{brandId}, name = #{name}, subtitle = #{subtitle},
                main_image = #{mainImage}, images = #{images}, description = #{description},
                product_type = #{productType}, spec_defs = #{specDefs},
                virtual_delivery_type = #{virtualDeliveryType}, auto_delivery = #{autoDelivery},
                virtual_file_url = #{virtualFileUrl}, membership_days = #{membershipDays}, freight_template_id = #{freightTemplateId},
                weight_grams = #{weightGrams}, length_mm = #{lengthMm}, width_mm = #{widthMm}, height_mm = #{heightMm},
                ship_address = #{shipAddress}, status = #{status}, approved = #{approved},
                reject_reason = #{rejectReason}
            WHERE id = #{id}
            """)
    int updateSpu(ProductSpu spu);

    @Update("UPDATE product_spu SET status = #{status}, approved = #{approved}, reject_reason = #{rejectReason} WHERE id = #{id}")
    int updateSpuStatus(@Param("id") Long id, @Param("status") String status,
                        @Param("approved") boolean approved, @Param("rejectReason") String rejectReason);

    @Update("UPDATE product_spu SET status = 'ON_SALE', published_at = NOW() WHERE id = #{id}")
    int markOnSale(Long id);

    @Update("""
            UPDATE product_spu SET reject_reason = #{reason}
            WHERE id = #{spuId} AND status = 'PENDING_REVIEW'
            """)
    int updatePendingReviewReason(@Param("spuId") Long spuId, @Param("reason") String reason);

    @Update("""
            UPDATE product_revision SET reason = #{reason}
            WHERE spu_id = #{spuId} AND status = 'PENDING'
            """)
    int updatePendingRevisionReason(@Param("spuId") Long spuId, @Param("reason") String reason);

    @Select("""
            SELECT COUNT(*) FROM product_revision
            WHERE spu_id = #{spuId} AND status = 'PENDING'
              AND JSON_UNQUOTE(JSON_EXTRACT(new_payload, '$.productType')) = 'VIRTUAL'
              AND JSON_UNQUOTE(JSON_EXTRACT(new_payload, '$.virtualDeliveryType')) IN ('CARD_KEY', 'REDEEM_CODE')
            """)
    int countPendingVirtualCardRevision(Long spuId);

    // ---------------- 公开检索 ----------------

    @Select("""
            <script>
            SELECT s.*, sh.shop_name AS shop_name, c.name AS category_name, b.name AS brand_name
            FROM product_spu s
            LEFT JOIN shop sh ON sh.id = s.shop_id
            LEFT JOIN product_category c ON c.id = s.category_id
            LEFT JOIN product_brand b ON b.id = s.brand_id
            JOIN shop sh0 ON sh0.id = s.shop_id AND sh0.status = 'OPEN'
            WHERE s.status = 'ON_SALE'
            AND EXISTS (SELECT 1 FROM product_sku k0 WHERE k0.spu_id = s.id AND k0.status = 'ACTIVE')
            <if test="categoryId != null">
                AND (s.category_id = #{categoryId} OR s.category_id IN (SELECT id FROM product_category WHERE parent_id = #{categoryId}))
            </if>
            <if test="shopId != null">
                AND s.shop_id = #{shopId}
            </if>
            <if test="brandId != null">
                AND s.brand_id = #{brandId}
            </if>
            <if test="freeShipping != null and freeShipping">
                AND EXISTS (SELECT 1 FROM freight_template ft WHERE ft.id = s.freight_template_id AND ft.status = 'ACTIVE' AND ft.free_enabled = 1 AND (ft.free_amount IS NULL OR ft.free_amount = 0))
            </if>
            <if test="shipFrom != null and shipFrom != ''">
                AND s.ship_address LIKE CONCAT('%', #{shipFrom}, '%')
            </if>
            <if test="keyword != null and keyword != ''">
                AND (s.name LIKE CONCAT('%', #{keyword}, '%')
                     OR s.subtitle LIKE CONCAT('%', #{keyword}, '%')
                     OR sh.shop_name LIKE CONCAT('%', #{keyword}, '%')
                     OR b.name LIKE CONCAT('%', #{keyword}, '%'))
            </if>
            <if test="selfShop != null and selfShop">
                AND sh0.shop_type = 'SELF'
            </if>
            <if test="returnable != null and returnable">
                AND s.product_type = 'PHYSICAL'
            </if>
            <if test="minPrice != null">
                AND (SELECT MIN(k.price) FROM product_sku k WHERE k.spu_id = s.id AND k.status = 'ACTIVE') &gt;= #{minPrice}
            </if>
            <if test="maxPrice != null">
                AND (SELECT MIN(k.price) FROM product_sku k WHERE k.spu_id = s.id AND k.status = 'ACTIVE') &lt;= #{maxPrice}
            </if>
            <if test="inStock != null and inStock">
                AND EXISTS (SELECT 1 FROM product_sku k2 JOIN sku_inventory inv ON inv.sku_id = k2.id
                            WHERE k2.spu_id = s.id AND k2.status = 'ACTIVE' AND inv.available &gt; 0)
            </if>
            <if test="sort == 'sales'"> ORDER BY s.sales_count DESC, s.id DESC</if>
            <if test="sort == 'priceAsc'"> ORDER BY (SELECT MIN(k.price) FROM product_sku k WHERE k.spu_id = s.id AND k.status = 'ACTIVE') ASC, s.id DESC</if>
            <if test="sort == 'priceDesc'"> ORDER BY (SELECT MIN(k.price) FROM product_sku k WHERE k.spu_id = s.id AND k.status = 'ACTIVE') DESC, s.id DESC</if>
            <if test="sort == null or sort == '' or sort == 'new'"> ORDER BY COALESCE(s.published_at, s.created_at) DESC, s.id DESC</if>
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<ProductSpu> searchPublic(@Param("categoryId") Long categoryId,
                                  @Param("shopId") Long shopId,
                                  @Param("brandId") Long brandId,
                                  @Param("keyword") String keyword,
                                  @Param("minPrice") BigDecimal minPrice,
                                  @Param("maxPrice") BigDecimal maxPrice,
                                  @Param("inStock") Boolean inStock,
                                  @Param("freeShipping") Boolean freeShipping,
                                  @Param("shipFrom") String shipFrom,
                                  @Param("selfShop") Boolean selfShop,
                                  @Param("returnable") Boolean returnable,
                                  @Param("sort") String sort,
                                  @Param("offset") int offset,
                                  @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM product_spu s
            LEFT JOIN product_brand b0 ON b0.id = s.brand_id
            JOIN shop sh0 ON sh0.id = s.shop_id AND sh0.status = 'OPEN'
            WHERE s.status = 'ON_SALE'
            AND EXISTS (SELECT 1 FROM product_sku k0 WHERE k0.spu_id = s.id AND k0.status = 'ACTIVE')
            <if test="categoryId != null">
                AND (s.category_id = #{categoryId} OR s.category_id IN (SELECT id FROM product_category WHERE parent_id = #{categoryId}))
            </if>
            <if test="shopId != null">
                AND s.shop_id = #{shopId}
            </if>
            <if test="brandId != null">
                AND s.brand_id = #{brandId}
            </if>
            <if test="freeShipping != null and freeShipping">
                AND EXISTS (SELECT 1 FROM freight_template ft WHERE ft.id = s.freight_template_id AND ft.status = 'ACTIVE' AND ft.free_enabled = 1 AND (ft.free_amount IS NULL OR ft.free_amount = 0))
            </if>
            <if test="shipFrom != null and shipFrom != ''">
                AND s.ship_address LIKE CONCAT('%', #{shipFrom}, '%')
            </if>
            <if test="keyword != null and keyword != ''">
                AND (s.name LIKE CONCAT('%', #{keyword}, '%')
                     OR s.subtitle LIKE CONCAT('%', #{keyword}, '%')
                     OR sh0.shop_name LIKE CONCAT('%', #{keyword}, '%')
                     OR b0.name LIKE CONCAT('%', #{keyword}, '%'))
            </if>
            <if test="selfShop != null and selfShop">
                AND sh0.shop_type = 'SELF'
            </if>
            <if test="returnable != null and returnable">
                AND s.product_type = 'PHYSICAL'
            </if>
            <if test="minPrice != null">
                AND (SELECT MIN(k.price) FROM product_sku k WHERE k.spu_id = s.id AND k.status = 'ACTIVE') &gt;= #{minPrice}
            </if>
            <if test="maxPrice != null">
                AND (SELECT MIN(k.price) FROM product_sku k WHERE k.spu_id = s.id AND k.status = 'ACTIVE') &lt;= #{maxPrice}
            </if>
            <if test="inStock != null and inStock">
                AND EXISTS (SELECT 1 FROM product_sku k2 JOIN sku_inventory inv ON inv.sku_id = k2.id
                            WHERE k2.spu_id = s.id AND k2.status = 'ACTIVE' AND inv.available &gt; 0)
            </if>
            </script>
            """)
    long countPublic(@Param("categoryId") Long categoryId,
                     @Param("shopId") Long shopId,
                     @Param("brandId") Long brandId,
                     @Param("keyword") String keyword,
                     @Param("minPrice") BigDecimal minPrice,
                     @Param("maxPrice") BigDecimal maxPrice,
                     @Param("inStock") Boolean inStock,
                     @Param("freeShipping") Boolean freeShipping,
                     @Param("shipFrom") String shipFrom,
                     @Param("selfShop") Boolean selfShop,
                     @Param("returnable") Boolean returnable);

    // ---------------- SKU ----------------

    @Select("SELECT * FROM product_sku WHERE spu_id = #{spuId} ORDER BY id")
    List<ProductSku> listSkusBySpu(Long spuId);

    @Select("""
            <script>
            SELECT * FROM product_sku WHERE spu_id IN
            <foreach collection="spuIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY id
            </script>
            """)
    List<ProductSku> listSkusBySpuIds(@Param("spuIds") List<Long> spuIds);

    @Select("SELECT * FROM product_sku WHERE id = #{id}")
    ProductSku findSkuById(Long id);

    @Select("SELECT * FROM product_sku WHERE spu_id = #{spuId} AND sku_code = #{skuCode} AND id <> #{excludeId}")
    ProductSku findSkuByCode(@Param("spuId") Long spuId, @Param("skuCode") String skuCode, @Param("excludeId") Long excludeId);

    @Insert("""
            INSERT INTO product_sku(spu_id, sku_code, spec_json, price, original_price, image_url, status)
            VALUES(#{spuId}, #{skuCode}, #{specJson}, #{price}, #{originalPrice}, #{imageUrl}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertSku(ProductSku sku);

    @Update("""
            UPDATE product_sku SET sku_code = #{skuCode}, spec_json = #{specJson}, price = #{price},
                original_price = #{originalPrice}, image_url = #{imageUrl}, status = #{status}
            WHERE id = #{id}
            """)
    int updateSku(ProductSku sku);

    // ---------------- 审核记录 ----------------

    @Insert("""
            INSERT INTO product_review_record(spu_id, action, operator_id, operator_name, reason)
            VALUES(#{spuId}, #{action}, #{operatorId}, #{operatorName}, #{reason})
            """)
    int insertReview(ProductReviewRecord record);

    @Select("SELECT * FROM product_review_record WHERE spu_id = #{spuId} ORDER BY id DESC")
    List<ProductReviewRecord> listReviews(Long spuId);
}
