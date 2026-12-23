package com.miaomiao.order.mapper;

import com.miaomiao.order.entity.OrderSub;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface OrderSubMapper {

    @Insert("""
            INSERT INTO order_sub(order_id, order_no, sub_order_no, shop_id, shop_name, user_id, status,
                                  goods_amount, freight_amount, payable_amount, coupon_amount,
                                  receiver_name, receiver_phone, receiver_region, receiver_address, buyer_remark)
            VALUES(#{orderId}, #{orderNo}, #{subOrderNo}, #{shopId}, #{shopName}, #{userId}, #{status},
                   #{goodsAmount}, #{freightAmount}, #{payableAmount}, #{couponAmount},
                   #{receiverName}, #{receiverPhone}, #{receiverRegion}, #{receiverAddress}, #{buyerRemark})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OrderSub sub);

    @Select("SELECT * FROM order_sub WHERE id = #{id}")
    OrderSub findById(Long id);

    @Select("SELECT * FROM order_sub WHERE order_id = #{orderId} ORDER BY id ASC")
    List<OrderSub> listByOrderId(Long orderId);

    @Update("UPDATE order_sub SET status = #{to} WHERE order_id = #{orderId} AND status = #{from}")
    int updateStatusByOrder(@Param("orderId") Long orderId, @Param("from") String from, @Param("to") String to);

    @Update("""
            UPDATE order_sub SET status = #{to}, completed_at = #{completedAt}
            WHERE id = #{id} AND status = #{from}
            """)
    int updateStatusById(@Param("id") Long id, @Param("from") String from, @Param("to") String to,
                         @Param("completedAt") java.time.LocalDateTime completedAt);

    @Update("UPDATE order_sub SET status = #{to} WHERE order_id = #{orderId}")
    int forceStatusByOrder(@Param("orderId") Long orderId, @Param("to") String to);
}