package com.miaomiao.wallet.mapper;

import com.miaomiao.wallet.entity.RechargeOrder;
import com.miaomiao.wallet.entity.UserWallet;
import com.miaomiao.wallet.entity.WalletRecord;
import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface WalletMapper {

    // ================= 钱包 =================

    @Insert("INSERT IGNORE INTO user_wallet(user_id, balance, version) VALUES(#{userId}, 0, 0)")
    int ensureWallet(Long userId);

    @Select("SELECT * FROM user_wallet WHERE user_id = #{userId}")
    UserWallet findByUserId(Long userId);

    @Select("SELECT * FROM user_wallet WHERE user_id = #{userId} FOR UPDATE")
    UserWallet findByUserIdForUpdate(Long userId);

    /** 扣款：带余额条件与版本号的乐观更新（调用前已持有行锁） */
    @Update("""
            UPDATE user_wallet
            SET balance = balance - #{amount}, version = version + 1
            WHERE user_id = #{userId} AND version = #{version} AND balance >= #{amount}
            """)
    int deduct(@Param("userId") Long userId, @Param("amount") BigDecimal amount, @Param("version") Integer version);

    @Update("""
            UPDATE user_wallet
            SET balance = balance + #{amount}, version = version + 1
            WHERE user_id = #{userId}
            """)
    int credit(@Param("userId") Long userId, @Param("amount") BigDecimal amount);

    // ================= 流水 =================

    @Insert("""
            INSERT INTO wallet_record(user_id, type, amount, balance_after, related_no, remark)
            VALUES(#{userId}, #{type}, #{amount}, #{balanceAfter}, #{relatedNo}, #{remark})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertRecord(WalletRecord record);

    @Select("<script>SELECT * FROM wallet_record WHERE user_id = #{userId}" +
            "<if test=\"type != null and type != ''\"> AND type = #{type}</if>" +
            " ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<WalletRecord> listRecords(@Param("userId") Long userId, @Param("type") String type,
                                   @Param("offset") int offset, @Param("limit") int limit);

    @Select("<script>SELECT COUNT(*) FROM wallet_record WHERE user_id = #{userId}" +
            "<if test=\"type != null and type != ''\"> AND type = #{type}</if></script>")
    long countRecords(@Param("userId") Long userId, @Param("type") String type);

    @Select("SELECT COALESCE(SUM(amount), 0) FROM wallet_record WHERE user_id = #{userId} AND type = #{type}")
    BigDecimal sumByType(@Param("userId") Long userId, @Param("type") String type);

    @Select("SELECT payment_method FROM order_main WHERE id = #{orderId}")
    String findOrderPaymentMethod(Long orderId);

    @Select("SELECT COUNT(*) FROM wallet_record WHERE related_no = #{relatedNo} AND type = #{type}")
    int countRecordByRelated(@Param("relatedNo") String relatedNo, @Param("type") String type);

    // ================= 充值单 =================

    @Insert("""
            INSERT INTO recharge_order(recharge_no, user_id, amount, status)
            VALUES(#{rechargeNo}, #{userId}, #{amount}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertRecharge(RechargeOrder order);

    @Select("SELECT * FROM recharge_order WHERE recharge_no = #{rechargeNo}")
    RechargeOrder findRechargeByNo(String rechargeNo);

    @Select("SELECT * FROM recharge_order WHERE id = #{id}")
    RechargeOrder findRechargeById(Long id);

    @Select("SELECT * FROM recharge_order WHERE id = #{id} FOR UPDATE")
    RechargeOrder findRechargeByIdForUpdate(Long id);

    @Select("SELECT * FROM recharge_order WHERE id = #{id} AND user_id = #{userId}")
    RechargeOrder findOwnedRecharge(@Param("id") Long id, @Param("userId") Long userId);

    @Update("""
            UPDATE recharge_order SET status = 'WAITING_REVIEW',
                   transfer_amount = #{transferAmount}, transfer_time = #{transferTime},
                   transfer_remark = #{transferRemark}, transfer_account = #{transferAccount},
                   proof_image_url = #{proofImageUrl}
            WHERE id = #{id} AND user_id = #{userId} AND status = 'PENDING_TRANSFER'
            """)
    int confirmTransfer(@Param("id") Long id, @Param("userId") Long userId,
                        @Param("transferAmount") BigDecimal transferAmount,
                        @Param("transferTime") LocalDateTime transferTime,
                        @Param("transferRemark") String transferRemark,
                        @Param("transferAccount") String transferAccount,
                        @Param("proofImageUrl") String proofImageUrl);

    @Update("""
            UPDATE recharge_order SET status = 'FIRST_APPROVED', first_reviewer = #{reviewer},
                   first_reviewed_at = #{now}, first_approved_amount = #{approvedAmount}, review_remark = #{remark}
            WHERE id = #{id} AND status = 'WAITING_REVIEW'
            """)
    int firstReview(@Param("id") Long id, @Param("reviewer") Long reviewer,
                    @Param("now") LocalDateTime now, @Param("approvedAmount") BigDecimal approvedAmount,
                    @Param("remark") String remark);

    @Update("""
            UPDATE recharge_order SET status = 'APPROVED', reviewer = #{reviewer}, reviewed_at = #{reviewedAt},
                   approved_amount = #{approvedAmount}, review_remark = #{reviewRemark}
            WHERE id = #{id} AND status IN ('WAITING_REVIEW','FIRST_APPROVED')
            """)
    int finalReview(@Param("id") Long id, @Param("reviewer") Long reviewer,
                    @Param("reviewedAt") LocalDateTime reviewedAt,
                    @Param("approvedAmount") BigDecimal approvedAmount,
                    @Param("reviewRemark") String reviewRemark);

    @Select("SELECT * FROM recharge_order WHERE transfer_remark = #{transferRemark} LIMIT 1")
    RechargeOrder findRechargeByTransferRemark(String transferRemark);

    @Select("SELECT COUNT(*) FROM recharge_order WHERE user_id = #{userId} AND status IN ('PENDING_TRANSFER','WAITING_REVIEW')")
    long countActiveRecharges(Long userId);

    @Select("SELECT COUNT(*) FROM recharge_order WHERE user_id = #{userId} AND status = 'WAITING_REVIEW'")
    long countWaitingReviewRecharges(Long userId);

    /** 用户取消待转账充值单 */
    @Update("""
            UPDATE recharge_order SET status = 'CANCELLED', reviewed_at = #{now}
            WHERE id = #{id} AND user_id = #{userId} AND status = 'PENDING_TRANSFER'
            """)
    int cancelPending(@Param("id") Long id, @Param("userId") Long userId, @Param("now") LocalDateTime now);

    /** 查询时判定过期：超过 24 小时未转账的待转账单自动置为已取消（按用户） */
    @Update("""
            UPDATE recharge_order SET status = 'CANCELLED', reviewed_at = #{now}
            WHERE user_id = #{userId} AND status = 'PENDING_TRANSFER' AND created_at < #{deadline}
            """)
    int expirePendingByUser(@Param("userId") Long userId, @Param("deadline") LocalDateTime deadline,
                            @Param("now") LocalDateTime now);

    /** 查询时判定过期（管理端列表） */
    @Update("""
            UPDATE recharge_order SET status = 'CANCELLED', reviewed_at = #{now}
            WHERE status = 'PENDING_TRANSFER' AND created_at < #{deadline}
            """)
    int expireAllPending(@Param("deadline") LocalDateTime deadline, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE recharge_order SET status = #{status}, reviewer = #{reviewer}, reviewed_at = #{reviewedAt},
                   reject_reason = #{rejectReason}, approved_amount = #{approvedAmount},
                   review_remark = #{reviewRemark}
            WHERE id = #{id} AND status IN ('WAITING_REVIEW','FIRST_APPROVED')
            """)
    int review(@Param("id") Long id, @Param("status") String status,
               @Param("reviewer") Long reviewer, @Param("reviewedAt") LocalDateTime reviewedAt,
               @Param("rejectReason") String rejectReason,
               @Param("approvedAmount") BigDecimal approvedAmount,
               @Param("reviewRemark") String reviewRemark);

    @Select("<script>SELECT * FROM recharge_order WHERE user_id = #{userId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<RechargeOrder> listMyRecharges(@Param("userId") Long userId, @Param("offset") int offset, @Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM recharge_order WHERE user_id = #{userId}")
    long countMyRecharges(Long userId);

    String ADMIN_VIEW = """
            SELECT r.*, u.username AS username, u.nickname AS nickname
            FROM recharge_order r
            JOIN sys_user u ON u.id = r.user_id
            """;

    @Select("<script>" + ADMIN_VIEW + " WHERE 1 = 1" +
            "<if test=\"status != null and status != ''\"> AND r.status = #{status}</if>" +
            " ORDER BY r.id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<RechargeOrder> adminListRecharges(@Param("status") String status,
                                           @Param("offset") int offset, @Param("limit") int limit);

    @Select("<script>SELECT COUNT(*) FROM recharge_order r WHERE 1 = 1" +
            "<if test=\"status != null and status != ''\"> AND r.status = #{status}</if></script>")
    long adminCountRecharges(@Param("status") String status);

    // ================= 管理员喵币账户/流水查询 =================

    String ADMIN_WALLET_VIEW = """
            SELECT u.id, u.username, u.nickname, u.status, u.created_at,
                   COALESCE(w.balance, 0) AS balance, COALESCE(w.version, 0) AS version
            FROM sys_user u LEFT JOIN user_wallet w ON w.user_id = u.id
            """;

    @Select("<script>" + ADMIN_WALLET_VIEW + " WHERE 1 = 1" +
            "<if test=\"keyword != null and keyword != ''\"> AND (u.username LIKE CONCAT('%', #{keyword}, '%') OR u.nickname LIKE CONCAT('%', #{keyword}, '%') OR CAST(u.id AS CHAR) = #{keyword})</if>" +
            " ORDER BY u.id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<java.util.Map<String, Object>> adminListWallets(@Param("keyword") String keyword,
                                                         @Param("offset") int offset, @Param("limit") int limit);

    @Select("<script>SELECT COUNT(*) FROM sys_user u WHERE 1 = 1" +
            "<if test=\"keyword != null and keyword != ''\"> AND (u.username LIKE CONCAT('%', #{keyword}, '%') OR u.nickname LIKE CONCAT('%', #{keyword}, '%') OR CAST(u.id AS CHAR) = #{keyword})</if></script>")
    long adminCountWallets(@Param("keyword") String keyword);

    @Select("<script>SELECT * FROM wallet_record WHERE user_id = #{userId}" +
            "<if test=\"type != null and type != ''\"> AND type = #{type}</if>" +
            " ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<WalletRecord> adminListUserRecords(@Param("userId") Long userId, @Param("type") String type,
                                            @Param("offset") int offset, @Param("limit") int limit);

    @Select("<script>SELECT COUNT(*) FROM wallet_record WHERE user_id = #{userId}" +
            "<if test=\"type != null and type != ''\"> AND type = #{type}</if></script>")
    long adminCountUserRecords(@Param("userId") Long userId, @Param("type") String type);
}