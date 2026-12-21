package com.miaomiao.order.mapper;

import com.miaomiao.order.entity.OrderStatusLog;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface OrderStatusLogMapper {

    @Insert("""
            INSERT INTO order_status_log(order_id, sub_order_id, from_status, to_status, operator_type, operator_id, remark)
            VALUES(#{orderId}, #{subOrderId}, #{fromStatus}, #{toStatus}, #{operatorType}, #{operatorId}, #{remark})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OrderStatusLog log);

    @Select("SELECT * FROM order_status_log WHERE order_id = #{orderId} ORDER BY id ASC")
    List<OrderStatusLog> listByOrderId(Long orderId);
}