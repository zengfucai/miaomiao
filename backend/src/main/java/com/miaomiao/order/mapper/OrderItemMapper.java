package com.miaomiao.order.mapper;

import com.miaomiao.order.entity.OrderItem;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface OrderItemMapper {

    @Insert("""
            INSERT INTO order_item(order_id, sub_order_id, shop_id, spu_id, sku_id, spu_name, sku_code, spec_json,
                                   image_url, product_type, virtual_delivery_type, virtual_file_url, unit_price, quantity, total_amount, coupon_amount)
            VALUES(#{orderId}, #{subOrderId}, #{shopId}, #{spuId}, #{skuId}, #{spuName}, #{skuCode}, #{specJson},
                   #{imageUrl}, #{productType}, #{virtualDeliveryType}, #{virtualFileUrl}, #{unitPrice}, #{quantity}, #{totalAmount}, #{couponAmount})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OrderItem item);

    @Select("SELECT * FROM order_item WHERE id = #{id}")
    OrderItem findById(Long id);

    @Select("SELECT * FROM order_item WHERE order_id = #{orderId} ORDER BY id ASC")
    List<OrderItem> listByOrderId(Long orderId);

    @Select("SELECT * FROM order_item WHERE sub_order_id = #{subOrderId} ORDER BY id ASC")
    List<OrderItem> listBySubOrderId(Long subOrderId);

    @Select("SELECT * FROM order_item WHERE order_id = #{orderId} AND product_type = 'VIRTUAL' " +
            "AND virtual_delivery_type = 'CARD_KEY' ORDER BY id ASC")
    List<OrderItem> listCardKeyItems(Long orderId);
}