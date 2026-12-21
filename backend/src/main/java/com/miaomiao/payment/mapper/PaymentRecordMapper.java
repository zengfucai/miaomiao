package com.miaomiao.payment.mapper;

import com.miaomiao.payment.entity.PaymentRecord;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface PaymentRecordMapper {

    @Insert("""
            INSERT INTO payment_record(payment_no, order_id, order_no, user_id, method, amount, status,
                                       channel_txn_no, payer_name, remark, paid_at)
            VALUES(#{paymentNo}, #{orderId}, #{orderNo}, #{userId}, #{method}, #{amount}, #{status},
                   #{channelTxnNo}, #{payerName}, #{remark}, #{paidAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(PaymentRecord record);

    @Select("SELECT * FROM payment_record WHERE id = #{id}")
    PaymentRecord findById(Long id);

    @Select("SELECT * FROM payment_record WHERE id = #{id} FOR UPDATE")
    PaymentRecord findByIdForUpdate(Long id);

    @Select("SELECT * FROM payment_record WHERE order_id = #{orderId} ORDER BY id DESC")
    List<PaymentRecord> listByOrderId(Long orderId);

    @Update("""
            UPDATE payment_record SET status = 'SUCCESS', paid_at = #{paidAt}, reviewed_by = #{reviewedBy},
                   reviewed_at = #{reviewedAt}, review_remark = #{reviewRemark}
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int markSuccess(@Param("id") Long id, @Param("paidAt") LocalDateTime paidAt,
                    @Param("reviewedBy") Long reviewedBy, @Param("reviewedAt") LocalDateTime reviewedAt,
                    @Param("reviewRemark") String reviewRemark);

    @Update("""
            UPDATE payment_record SET status = 'FAILED', reviewed_by = #{reviewedBy}, reviewed_at = #{reviewedAt},
                   review_remark = #{reviewRemark}
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int markFailed(@Param("id") Long id, @Param("reviewedBy") Long reviewedBy,
                   @Param("reviewedAt") LocalDateTime reviewedAt, @Param("reviewRemark") String reviewRemark);

    @Update("UPDATE payment_record SET status = 'CANCELLED' WHERE order_id = #{orderId} AND status = 'PENDING'")
    int cancelPendingByOrder(Long orderId);

    String VIEW = """
            SELECT p.*, o.status AS order_status, COALESCE(u.nickname, u.username) AS buyer_name
            FROM payment_record p
            JOIN order_main o ON o.id = p.order_id
            JOIN sys_user u ON u.id = p.user_id
            WHERE p.method = 'OFFLINE_TRANSFER'
            """;

    @Select("<script>" + VIEW +
            "<if test=\"status != null and status != ''\"> AND p.status = #{status}</if>" +
            " ORDER BY p.id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<PaymentRecord> listOffline(@Param("status") String status, @Param("offset") int offset, @Param("limit") int limit);

    @Select("<script>SELECT COUNT(*) FROM payment_record p WHERE p.method = 'OFFLINE_TRANSFER'" +
            "<if test=\"status != null and status != ''\"> AND p.status = #{status}</if></script>")
    long countOffline(@Param("status") String status);
}