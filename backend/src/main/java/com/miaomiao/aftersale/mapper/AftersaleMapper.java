package com.miaomiao.aftersale.mapper;

import com.miaomiao.aftersale.entity.AfterSale;
import com.miaomiao.aftersale.entity.AfterSaleLog;
import com.miaomiao.aftersale.entity.RefundRecord;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AftersaleMapper {

    String VIEW_COLS = "a.*, m.order_no, s.shop_name, u.nickname AS buyer_name, i.spu_name, i.sku_code, " +
            "i.spec_json, i.image_url, i.unit_price, i.product_type, i.virtual_delivery_type, " +
            "CASE WHEN u.nickname IS NULL OR u.nickname = '' THEN u.username ELSE u.nickname END AS buyer_display ";

    @Insert("""
            INSERT INTO aftersale(after_sale_no, order_id, sub_order_id, shop_id, order_item_id, user_id, type,
                                  quantity, refund_amount, freight_refund_amount, reason, description, evidence, status)
            VALUES(#{afterSaleNo}, #{orderId}, #{subOrderId}, #{shopId}, #{orderItemId}, #{userId}, #{type},
                   #{quantity}, #{refundAmount}, #{freightRefundAmount}, #{reason}, #{description}, #{evidence}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(AfterSale a);

    @Select("SELECT * FROM aftersale WHERE id = #{id}")
    AfterSale findById(Long id);

    @Select("SELECT * FROM aftersale WHERE id = #{id} FOR UPDATE")
    AfterSale lockById(Long id);

    @Select("SELECT " + VIEW_COLS + """
            FROM aftersale a
            JOIN order_main m ON m.id = a.order_id
            JOIN order_sub s ON s.id = a.sub_order_id
            JOIN order_item i ON i.id = a.order_item_id
            LEFT JOIN sys_user u ON u.id = a.user_id
            WHERE a.id = #{id}
            """)
    AfterSale findViewById(Long id);

    @Select("SELECT COALESCE(SUM(quantity), 0) FROM aftersale WHERE order_item_id = #{itemId} " +
            "AND status IN ('PENDING','WAIT_RETURN','RETURNED','REJECTED','PLATFORM')")
    int sumActiveQuantity(Long itemId);

    @Select("SELECT COUNT(*) FROM aftersale WHERE order_item_id = #{itemId} AND status IN ('PENDING','WAIT_RETURN','RETURNED','REJECTED','PLATFORM')")
    int countActiveByItem(Long itemId);

    // ---------------- 状态更新 ----------------

    @Update("UPDATE aftersale SET status = #{to}, merchant_remark = #{remark} WHERE id = #{id} AND status = #{from}")
    int merchantTransition(@Param("id") Long id, @Param("from") String from, @Param("to") String to, @Param("remark") String remark);

    @Update("UPDATE aftersale SET status = 'REJECTED', reject_reason = #{reason}, merchant_remark = #{remark} WHERE id = #{id} AND status = 'PENDING'")
    int merchantReject(@Param("id") Long id, @Param("reason") String reason, @Param("remark") String remark);

    @Update("UPDATE aftersale SET status = 'RETURNED', return_carrier = #{carrier}, return_tracking_no = #{trackingNo}, return_shipped_at = #{now} WHERE id = #{id} AND status = 'WAIT_RETURN'")
    int markReturnShipped(@Param("id") Long id, @Param("carrier") String carrier, @Param("trackingNo") String trackingNo, @Param("now") LocalDateTime now);

    @Update("UPDATE aftersale SET status = 'PLATFORM', platform_remark = #{remark}, platform_time = NOW() WHERE id = #{id} AND status = 'REJECTED' AND user_id = #{userId}")
    int applyPlatform(@Param("id") Long id, @Param("userId") Long userId, @Param("remark") String remark);

    @Update("""
            UPDATE aftersale SET status = 'CANCELLED', completed_at = NOW(), merchant_remark = #{remark}
            WHERE id = #{id} AND status = #{from} AND updated_at < #{deadline}
            """)
    int closeByTimeout(@Param("id") Long id, @Param("from") String from,
                       @Param("deadline") LocalDateTime deadline, @Param("remark") String remark);

    @Update("""
            UPDATE aftersale SET status = 'PLATFORM', platform_result = 'TIMEOUT', platform_remark = #{remark},
                   platform_time = #{now}
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int merchantTimeoutToPlatform(@Param("id") Long id, @Param("remark") String remark, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE aftersale SET status = #{to}, platform_result = #{result}, platform_remark = #{remark},
                   platform_operator_id = #{operatorId}, platform_time = #{now}
            WHERE id = #{id} AND status = 'PLATFORM'
            """)
    int platformResolve(@Param("id") Long id, @Param("to") String to, @Param("result") String result,
                        @Param("remark") String remark, @Param("operatorId") Long operatorId, @Param("now") LocalDateTime now);

    @Update("UPDATE aftersale SET status = 'CANCELLED' WHERE id = #{id} AND user_id = #{userId} AND status IN ('PENDING','WAIT_RETURN','REJECTED')")
    int cancelByBuyer(@Param("id") Long id, @Param("userId") Long userId);

    @Update("""
            UPDATE aftersale SET status = 'EXCHANGED', exchange_carrier = #{carrier}, exchange_tracking_no = #{trackingNo},
                   exchange_shipped_at = #{now}, completed_at = #{now}, merchant_remark = #{remark}
            WHERE id = #{id} AND status = 'RETURNED'
            """)
    int markExchanged(@Param("id") Long id, @Param("carrier") String carrier, @Param("trackingNo") String trackingNo,
                      @Param("remark") String remark, @Param("now") LocalDateTime now);

    @Update("UPDATE aftersale SET status = 'REFUNDED', completed_at = #{now} WHERE id = #{id} AND status IN ('PENDING','RETURNED','PLATFORM')")
    int markRefunded(@Param("id") Long id, @Param("now") LocalDateTime now);

    // ---------------- 日志 / 退款 ----------------

    @Insert("""
            INSERT INTO aftersale_log(after_sale_id, from_status, to_status, operator_type, operator_id, remark)
            VALUES(#{afterSaleId}, #{fromStatus}, #{toStatus}, #{operatorType}, #{operatorId}, #{remark})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertLog(AfterSaleLog log);

    @Select("SELECT * FROM aftersale_log WHERE after_sale_id = #{afterSaleId} ORDER BY id ASC")
    List<AfterSaleLog> listLogs(Long afterSaleId);

    @Insert("""
            INSERT INTO refund_record(refund_no, after_sale_id, order_id, sub_order_id, user_id, amount, type,
                                      channel, status, operator_type, operator_id, remark)
            VALUES(#{refundNo}, #{afterSaleId}, #{orderId}, #{subOrderId}, #{userId}, #{amount}, #{type},
                   #{channel}, #{status}, #{operatorType}, #{operatorId}, #{remark})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertRefund(RefundRecord record);

    @Select("SELECT * FROM refund_record WHERE after_sale_id = #{afterSaleId} ORDER BY id DESC")
    List<RefundRecord> listRefundsByAfterSale(Long afterSaleId);

    @Select("SELECT * FROM aftersale WHERE order_id = #{orderId} ORDER BY id ASC")
    List<AfterSale> listByOrderId(Long orderId);

    @Select("SELECT * FROM refund_record WHERE order_id = #{orderId} ORDER BY id DESC")
    List<RefundRecord> listRefundsByOrder(Long orderId);

    // ---------------- 列表查询 ----------------

    @Select("""
            <script>
            SELECT a.*, m.order_no, s.shop_name, i.spu_name, i.sku_code, i.spec_json, i.image_url, i.unit_price,
                   i.product_type, i.virtual_delivery_type
            FROM aftersale a
            JOIN order_main m ON m.id = a.order_id
            JOIN order_sub s ON s.id = a.sub_order_id
            JOIN order_item i ON i.id = a.order_item_id
            WHERE a.user_id = #{userId}
            <if test="status != null and status != ''"> AND a.status = #{status}</if>
            ORDER BY a.id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AfterSale> listByUser(@Param("userId") Long userId, @Param("status") String status,
                               @Param("offset") int offset, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM aftersale a WHERE a.user_id = #{userId}
            <if test="status != null and status != ''"> AND a.status = #{status}</if>
            </script>
            """)
    long countByUser(@Param("userId") Long userId, @Param("status") String status);

    @Select("""
            <script>
            SELECT a.*, m.order_no, s.shop_name, i.spu_name, i.sku_code, i.spec_json, i.image_url, i.unit_price,
                   i.product_type, i.virtual_delivery_type,
                   CASE WHEN u.nickname IS NULL OR u.nickname = '' THEN u.username ELSE u.nickname END AS buyer_name
            FROM aftersale a
            JOIN order_main m ON m.id = a.order_id
            JOIN order_sub s ON s.id = a.sub_order_id
            JOIN order_item i ON i.id = a.order_item_id
            LEFT JOIN sys_user u ON u.id = a.user_id
            WHERE a.shop_id = #{shopId}
            <choose>
              <when test="status == 'NEED_ACTION'"> AND a.status IN ('PENDING','RETURNED')</when>
              <when test="status != null and status != ''"> AND a.status = #{status}</when>
            </choose>
            <if test="keyword != null and keyword != ''">
              AND (a.after_sale_no LIKE CONCAT('%', #{keyword}, '%') OR m.order_no LIKE CONCAT('%', #{keyword}, '%')
                   OR i.spu_name LIKE CONCAT('%', #{keyword}, '%'))
            </if>
            ORDER BY a.id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AfterSale> listByShop(@Param("shopId") Long shopId, @Param("status") String status,
                               @Param("keyword") String keyword, @Param("offset") int offset, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM aftersale a
            JOIN order_main m ON m.id = a.order_id
            JOIN order_item i ON i.id = a.order_item_id
            WHERE a.shop_id = #{shopId}
            <choose>
              <when test="status == 'NEED_ACTION'"> AND a.status IN ('PENDING','RETURNED')</when>
              <when test="status != null and status != ''"> AND a.status = #{status}</when>
            </choose>
            <if test="keyword != null and keyword != ''">
              AND (a.after_sale_no LIKE CONCAT('%', #{keyword}, '%') OR m.order_no LIKE CONCAT('%', #{keyword}, '%')
                   OR i.spu_name LIKE CONCAT('%', #{keyword}, '%'))
            </if>
            </script>
            """)
    long countByShop(@Param("shopId") Long shopId, @Param("status") String status, @Param("keyword") String keyword);

    @Select("""
            <script>
            SELECT a.*, m.order_no, s.shop_name, i.spu_name, i.sku_code, i.spec_json, i.image_url, i.unit_price,
                   i.product_type, i.virtual_delivery_type, u.nickname AS buyer_name
            FROM aftersale a
            JOIN order_main m ON m.id = a.order_id
            JOIN order_sub s ON s.id = a.sub_order_id
            JOIN order_item i ON i.id = a.order_item_id
            LEFT JOIN sys_user u ON u.id = a.user_id
            <if test="status != null and status != ''"> WHERE a.status = #{status}</if>
            ORDER BY a.id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AfterSale> listAll(@Param("status") String status, @Param("offset") int offset, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM aftersale a
            <if test="status != null and status != ''"> WHERE a.status = #{status}</if>
            </script>
            """)
    long countAll(@Param("status") String status);
}