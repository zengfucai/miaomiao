package com.miaomiao.cart.mapper;

import com.miaomiao.cart.entity.CartItem;
import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.util.List;

@Mapper
public interface CartMapper {

    String VIEW_SELECT = """
            SELECT ci.*, sh.shop_name AS shop_name, sh.status AS shop_status,
                   s.name AS spu_name, s.subtitle AS subtitle, s.main_image AS main_image,
                   s.product_type AS product_type, s.virtual_delivery_type AS virtual_delivery_type,
                   s.freight_template_id AS freight_template_id, s.weight_grams AS weight_grams,
                   s.status AS spu_status,
                   k.sku_code AS sku_code, k.spec_json AS spec_json, k.price AS price,
                   k.original_price AS original_price, k.image_url AS sku_image, k.status AS sku_status,
                   COALESCE(inv.available, 0) AS available
            FROM cart_item ci
            JOIN shop sh ON sh.id = ci.shop_id
            JOIN product_spu s ON s.id = ci.spu_id
            JOIN product_sku k ON k.id = ci.sku_id
            LEFT JOIN sku_inventory inv ON inv.sku_id = ci.sku_id
            """;

    @Select(VIEW_SELECT + " WHERE ci.user_id = #{userId} ORDER BY ci.shop_id ASC, ci.id ASC")
    List<CartItem> listByUser(Long userId);

    @Select(VIEW_SELECT + " WHERE ci.id = #{id} AND ci.user_id = #{userId}")
    CartItem findView(@Param("id") Long id, @Param("userId") Long userId);

    @Select(VIEW_SELECT + " WHERE ci.user_id = #{userId} AND ci.sku_id = #{skuId}")
    CartItem findViewBySku(@Param("userId") Long userId, @Param("skuId") Long skuId);

    @Insert("""
            INSERT INTO cart_item(user_id, shop_id, spu_id, sku_id, quantity, checked)
            VALUES(#{userId}, #{shopId}, #{spuId}, #{skuId}, #{quantity}, #{checked})
            ON DUPLICATE KEY UPDATE quantity = quantity + VALUES(quantity), updated_at = CURRENT_TIMESTAMP
            """)
    int upsertAdd(CartItem item);

    @Update("UPDATE cart_item SET quantity = #{quantity} WHERE id = #{id} AND user_id = #{userId}")
    int updateQuantity(@Param("id") Long id, @Param("userId") Long userId, @Param("quantity") int quantity);

    @Update("UPDATE cart_item SET checked = #{checked} WHERE id = #{id} AND user_id = #{userId}")
    int updateChecked(@Param("id") Long id, @Param("userId") Long userId, @Param("checked") boolean checked);

    @Update("UPDATE cart_item SET checked = #{checked} WHERE user_id = #{userId}")
    int updateCheckedAll(@Param("userId") Long userId, @Param("checked") boolean checked);

    @Delete("DELETE FROM cart_item WHERE id = #{id} AND user_id = #{userId}")
    int delete(@Param("id") Long id, @Param("userId") Long userId);

    @Delete("DELETE FROM cart_item WHERE user_id = #{userId} AND checked = 1")
    int deleteChecked(Long userId);

    @Delete("""
            <script>
            DELETE FROM cart_item WHERE user_id = #{userId} AND id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    int deleteByIds(@Param("userId") Long userId, @Param("ids") List<Long> ids);

    @Select("SELECT COUNT(*) FROM cart_item WHERE user_id = #{userId}")
    long countDistinct(Long userId);

    @Select("SELECT COALESCE(SUM(quantity), 0) FROM cart_item WHERE user_id = #{userId}")
    long sumQuantity(Long userId);

    @Select("""
            INSERT INTO cart_item(user_id, shop_id, spu_id, sku_id, quantity, checked)
            VALUES(#{userId}, #{shopId}, #{spuId}, #{skuId}, #{quantity}, TRUE)
            ON DUPLICATE KEY UPDATE quantity = VALUES(quantity), checked = TRUE, updated_at = CURRENT_TIMESTAMP
            """)
    int resetItem(CartItem item);
}