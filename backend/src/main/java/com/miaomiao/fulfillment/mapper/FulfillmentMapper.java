package com.miaomiao.fulfillment.mapper;

import com.miaomiao.fulfillment.entity.OrderDelivery;
import com.miaomiao.fulfillment.entity.OrderDeliveryItem;
import com.miaomiao.fulfillment.entity.OrderLogisticsTrace;
import com.miaomiao.fulfillment.entity.OrderVirtualDelivery;
import com.miaomiao.order.entity.OrderSub;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface FulfillmentMapper {

    // ---------------- 发货包裹 ----------------

    @Insert("""
            INSERT INTO order_delivery(delivery_no, order_id, sub_order_id, shop_id, carrier, tracking_no, status,
                                       remark, shipped_by, shipped_at)
            VALUES(#{deliveryNo}, #{orderId}, #{subOrderId}, #{shopId}, #{carrier}, #{trackingNo}, #{status},
                   #{remark}, #{shippedBy}, #{shippedAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertDelivery(OrderDelivery delivery);

    @Insert("""
            INSERT INTO order_delivery_item(delivery_id, order_item_id, quantity)
            VALUES(#{deliveryId}, #{orderItemId}, #{quantity})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertDeliveryItem(OrderDeliveryItem item);

    @Insert("""
            INSERT INTO order_logistics_trace(delivery_id, trace_time, description, location)
            VALUES(#{deliveryId}, #{traceTime}, #{description}, #{location})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertTrace(OrderLogisticsTrace trace);

    @Select("SELECT * FROM order_delivery WHERE id = #{id}")
    OrderDelivery findDeliveryById(Long id);

    @Select("SELECT * FROM order_delivery WHERE sub_order_id = #{subOrderId} ORDER BY id ASC")
    List<OrderDelivery> listDeliveriesBySub(Long subOrderId);

    @Select("SELECT * FROM order_delivery WHERE order_id = #{orderId} ORDER BY id ASC")
    List<OrderDelivery> listDeliveriesByOrder(Long orderId);

    @Select("SELECT * FROM order_delivery_item WHERE delivery_id = #{deliveryId} ORDER BY id ASC")
    List<OrderDeliveryItem> listDeliveryItems(Long deliveryId);

    @Select("SELECT * FROM order_logistics_trace WHERE delivery_id = #{deliveryId} ORDER BY trace_time ASC, id ASC")
    List<OrderLogisticsTrace> listTraces(Long deliveryId);

    @Update("UPDATE order_delivery SET status = 'DELIVERED', delivered_at = #{now} WHERE sub_order_id = #{subOrderId} AND status <> 'DELIVERED'")
    int markDeliveredBySub(@Param("subOrderId") Long subOrderId, @Param("now") LocalDateTime now);

    // ---------------- 虚拟商品交付 ----------------

    @Insert("""
            INSERT INTO order_virtual_delivery(order_id, sub_order_id, order_item_id, shop_id, delivery_type,
                                               delivery_content, status, delivered_at)
            VALUES(#{orderId}, #{subOrderId}, #{orderItemId}, #{shopId}, #{deliveryType},
                   #{deliveryContent}, #{status}, #{deliveredAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertVirtualDelivery(OrderVirtualDelivery delivery);

    @Select("SELECT COUNT(*) FROM order_virtual_delivery WHERE order_item_id = #{orderItemId}")
    int countVirtualByItem(Long orderItemId);

    @Select("SELECT * FROM order_virtual_delivery WHERE order_id = #{orderId} ORDER BY id ASC")
    List<OrderVirtualDelivery> listVirtualByOrder(Long orderId);

    @Select("SELECT virtual_file_url FROM product_spu WHERE id = #{spuId}")
    String findVirtualFileUrl(Long spuId);

    // ---------------- 订单履约更新 ----------------

    @Select("SELECT * FROM order_item WHERE id = #{id} FOR UPDATE")
    com.miaomiao.order.entity.OrderItem lockItem(Long id);

    @Select("SELECT * FROM order_sub WHERE id = #{id} FOR UPDATE")
    OrderSub lockSub(Long id);

    @Select("SELECT * FROM order_sub WHERE id = #{id}")
    OrderSub findSub(Long id);

    @Select("SELECT * FROM order_item WHERE order_id = #{orderId} ORDER BY id ASC")
    List<com.miaomiao.order.entity.OrderItem> listItemsByOrder(Long orderId);

    @Select("SELECT * FROM order_item WHERE sub_order_id = #{subOrderId} ORDER BY id ASC")
    List<com.miaomiao.order.entity.OrderItem> listItemsBySub(Long subOrderId);

    @Update("""
            UPDATE order_item SET shipped_quantity = shipped_quantity + #{qty}
            WHERE id = #{itemId} AND shipped_quantity + refunded_quantity + #{qty} <= quantity
            """)
    int addShippedQuantity(@Param("itemId") Long itemId, @Param("qty") int qty);

    @Update("""
            UPDATE order_item SET refunded_quantity = refunded_quantity + #{qty}, refunded_amount = refunded_amount + #{amount}
            WHERE id = #{itemId} AND refunded_quantity + #{qty} <= quantity
            """)
    int addRefundedQuantity(@Param("itemId") Long itemId, @Param("qty") int qty, @Param("amount") java.math.BigDecimal amount);

    @Update("""
            UPDATE order_sub SET refunded_amount = refunded_amount + #{amount}
            WHERE id = #{subOrderId} AND refunded_amount + #{amount} <= payable_amount
            """)
    int addSubRefundedAmount(@Param("subOrderId") Long subOrderId, @Param("amount") java.math.BigDecimal amount);

    @Update("""
            UPDATE order_sub SET refunded_freight_amount = refunded_freight_amount + #{amount}
            WHERE id = #{subOrderId} AND refunded_freight_amount + #{amount} <= freight_amount
            """)
    int addSubRefundedFreight(@Param("subOrderId") Long subOrderId, @Param("amount") java.math.BigDecimal amount);

    @Update("""
            UPDATE order_main SET refunded_amount = refunded_amount + #{amount}
            WHERE id = #{orderId} AND refunded_amount + #{amount} <= paid_amount
            """)
    int addMainRefundedAmount(@Param("orderId") Long orderId, @Param("amount") java.math.BigDecimal amount);

    @Update("""
            UPDATE order_sub SET status = 'SHIPPED', shipped_at = COALESCE(shipped_at, #{now})
            WHERE id = #{subId} AND status = 'PAID'
            """)
    int markSubShipped(@Param("subId") Long subId, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE order_sub SET status = 'COMPLETED', completed_at = #{now}
            WHERE id = #{subId} AND status = 'SHIPPED'
            """)
    int markSubCompleted(@Param("subId") Long subId, @Param("now") LocalDateTime now);

    @Update("UPDATE order_sub SET status = 'REFUNDED', completed_at = #{now} WHERE id = #{subId} AND status IN ('PAID','SHIPPED','COMPLETED')")
    int markSubRefunded(@Param("subId") Long subId, @Param("now") LocalDateTime now);

    @Update("UPDATE order_main SET status = #{to} WHERE id = #{orderId}")
    int setMainStatus(@Param("orderId") Long orderId, @Param("to") String to);

    @Select("""
            <script>
            SELECT * FROM order_sub WHERE shop_id = #{shopId}
            <if test="status != null and status != ''"> AND status = #{status}</if>
            <if test="keyword != null and keyword != ''">
              AND (sub_order_no LIKE CONCAT('%', #{keyword}, '%') OR order_no LIKE CONCAT('%', #{keyword}, '%')
                   OR receiver_name LIKE CONCAT('%', #{keyword}, '%')
                   OR EXISTS (SELECT 1 FROM order_item oi WHERE oi.sub_order_id = order_sub.id AND oi.spu_name LIKE CONCAT('%', #{keyword}, '%')))
            </if>
            ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<OrderSub> listShopSubOrders(@Param("shopId") Long shopId, @Param("status") String status,
                                     @Param("keyword") String keyword, @Param("offset") int offset, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM order_sub WHERE shop_id = #{shopId}
            <if test="status != null and status != ''"> AND status = #{status}</if>
            <if test="keyword != null and keyword != ''">
              AND (sub_order_no LIKE CONCAT('%', #{keyword}, '%') OR order_no LIKE CONCAT('%', #{keyword}, '%')
                   OR receiver_name LIKE CONCAT('%', #{keyword}, '%')
                   OR EXISTS (SELECT 1 FROM order_item oi WHERE oi.sub_order_id = order_sub.id AND oi.spu_name LIKE CONCAT('%', #{keyword}, '%')))
            </if>
            </script>
            """)
    long countShopSubOrders(@Param("shopId") Long shopId, @Param("status") String status, @Param("keyword") String keyword);

    @Select("""
            SELECT s.sub_order_no, u.nickname AS buyer_name, u.username, m.status AS main_status,
                   s.receiver_address, s.buyer_remark
            FROM order_sub s
            JOIN order_main m ON m.id = s.order_id
            LEFT JOIN sys_user u ON u.id = s.user_id
            WHERE s.id = #{subId}
            """)
    Map<String, Object> findSubExtra(Long subId);

    @Select("SELECT * FROM order_sub WHERE status = 'SHIPPED' AND shipped_at IS NOT NULL AND shipped_at < #{before} ORDER BY shipped_at ASC LIMIT 100")
    List<OrderSub> findAutoConfirmableSubs(@Param("before") LocalDateTime before);
}