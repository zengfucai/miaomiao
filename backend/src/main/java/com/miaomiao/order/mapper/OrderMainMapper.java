package com.miaomiao.order.mapper;

import com.miaomiao.order.entity.OrderMain;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderMainMapper {

    @Insert("""
            INSERT INTO order_main(order_no, user_id, status, goods_amount, freight_amount, payable_amount, paid_amount,
                                   payment_method, receiver_name, receiver_phone, receiver_province_code,
                                   receiver_region, receiver_address, buyer_remark, pay_timeout_at, delivery_method,
                                   invoice_title, invoice_tax_no, invoice_email)
            VALUES(#{orderNo}, #{userId}, #{status}, #{goodsAmount}, #{freightAmount}, #{payableAmount}, #{paidAmount},
                   #{paymentMethod}, #{receiverName}, #{receiverPhone}, #{receiverProvinceCode},
                   #{receiverRegion}, #{receiverAddress}, #{buyerRemark}, #{payTimeoutAt}, #{deliveryMethod},
                   #{invoiceTitle}, #{invoiceTaxNo}, #{invoiceEmail})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OrderMain order);

    @Select("SELECT * FROM order_main WHERE id = #{id}")
    OrderMain findById(Long id);

    @Select("SELECT * FROM order_main WHERE id = #{id} FOR UPDATE")
    OrderMain findByIdForUpdate(Long id);

    @Select("SELECT * FROM order_main WHERE order_no = #{orderNo}")
    OrderMain findByOrderNo(String orderNo);

    @Update("""
            UPDATE order_main SET status = #{to}, payment_method = #{paymentMethod}, pay_timeout_at = #{payTimeoutAt}
            WHERE id = #{id} AND status = #{from}
            """)
    int updateStatusToReview(@Param("id") Long id, @Param("from") String from, @Param("to") String to,
                             @Param("paymentMethod") String paymentMethod, @Param("payTimeoutAt") LocalDateTime payTimeoutAt);

    @Update("""
            UPDATE order_main SET status = 'PAID', payment_method = #{method}, paid_amount = payable_amount,
                   paid_at = #{paidAt}, pay_timeout_at = NULL
            WHERE id = #{id} AND status = #{from} AND status <> 'CANCELLED'
            """)
    int markPaid(@Param("id") Long id, @Param("from") String from, @Param("method") String method,
                 @Param("paidAt") LocalDateTime paidAt);

    @Update("""
            UPDATE order_main SET status = 'CANCELLED', cancelled_at = #{cancelledAt}, cancel_reason = #{reason}
            WHERE id = #{id} AND status = #{from}
            """)
    int markCancelled(@Param("id") Long id, @Param("from") String from, @Param("cancelledAt") LocalDateTime cancelledAt,
                      @Param("reason") String reason);

    @Update("""
            UPDATE order_main SET status = 'PENDING_PAYMENT', payment_method = NULL, pay_timeout_at = #{payTimeoutAt}
            WHERE id = #{id} AND status = 'PAYMENT_REVIEW'
            """)
    int revertReviewToPending(@Param("id") Long id, @Param("payTimeoutAt") LocalDateTime payTimeoutAt);

    @Update("UPDATE order_main SET pay_timeout_at = #{payTimeoutAt} WHERE id = #{id} AND status = 'PAYMENT_REVIEW'")
    int updateReviewTimeout(@Param("id") Long id, @Param("payTimeoutAt") LocalDateTime payTimeoutAt);

    @Select("""
            <script>
            SELECT * FROM order_main WHERE user_id = #{userId}
            <if test="status != null and status != ''"> AND status = #{status}</if>
            <if test="keyword != null and keyword != ''"> AND order_no LIKE CONCAT('%', #{keyword}, '%')</if>
            ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<OrderMain> listByUser(@Param("userId") Long userId, @Param("status") String status,
                               @Param("keyword") String keyword, @Param("offset") int offset, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM order_main WHERE user_id = #{userId}
            <if test="status != null and status != ''"> AND status = #{status}</if>
            <if test="keyword != null and keyword != ''"> AND order_no LIKE CONCAT('%', #{keyword}, '%')</if>
            </script>
            """)
    long countByUser(@Param("userId") Long userId, @Param("status") String status, @Param("keyword") String keyword);

    @Select("SELECT * FROM order_main WHERE status = 'PENDING_PAYMENT' AND pay_timeout_at IS NOT NULL " +
            "AND pay_timeout_at < #{now} ORDER BY pay_timeout_at ASC LIMIT 100")
    List<OrderMain> findExpiredPending(LocalDateTime now);
}