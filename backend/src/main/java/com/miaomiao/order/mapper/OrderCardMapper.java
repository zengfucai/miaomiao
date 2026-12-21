package com.miaomiao.order.mapper;

import com.miaomiao.order.entity.OrderCard;
import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

@Mapper
public interface OrderCardMapper {

    @Insert("""
            INSERT INTO order_card(order_id, sub_order_id, order_item_id, sku_id, card_key_id)
            VALUES(#{orderId}, #{subOrderId}, #{orderItemId}, #{skuId}, #{cardKeyId})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OrderCard card);

    @Select("SELECT COUNT(*) FROM order_card WHERE order_item_id = #{orderItemId}")
    long countByOrderItem(Long orderItemId);

    @Select("""
            SELECT oc.id, oc.order_item_id AS orderItemId, oc.sub_order_id AS subOrderId, oc.sku_id AS skuId,
                   ck.card_content AS cardContent, ck.used_at AS usedAt
            FROM order_card oc JOIN card_key ck ON ck.id = oc.card_key_id
            WHERE oc.order_id = #{orderId} ORDER BY oc.id ASC
            """)
    List<Map<String, Object>> listCardViewsByOrder(Long orderId);
}