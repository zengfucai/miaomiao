package com.miaomiao.finance.mapper;

import com.miaomiao.finance.entity.*;
import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface FinanceMapper {

    // ---------------- 佣金规则 ----------------

    @Select("SELECT * FROM commission_rule ORDER BY priority DESC, id DESC")
    List<CommissionRule> listRules();

    @Select("SELECT * FROM commission_rule WHERE enabled = 1 ORDER BY priority DESC, id DESC")
    List<CommissionRule> listEnabledRules();

    @Select("SELECT * FROM commission_rule WHERE id = #{id}")
    CommissionRule findRuleById(Long id);

    @Insert("""
            INSERT INTO commission_rule(name, scope_type, scope_id, rate, priority, enabled, remark, created_by)
            VALUES(#{name}, #{scopeType}, #{scopeId}, #{rate}, #{priority}, #{enabled}, #{remark}, #{createdBy})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertRule(CommissionRule rule);

    @Update("""
            UPDATE commission_rule
            SET name = #{name}, scope_type = #{scopeType}, scope_id = #{scopeId}, rate = #{rate},
                priority = #{priority}, enabled = #{enabled}, remark = #{remark}
            WHERE id = #{id}
            """)
    int updateRule(CommissionRule rule);

    // ---------------- 佣金快照 ----------------

    @Insert("""
            INSERT INTO order_commission(order_id, sub_order_id, shop_id, order_item_id, spu_id, category_id,
                                         rule_id, rule_name, rate, base_amount, commission_amount,
                                         refunded_base_amount, refunded_commission_amount, status)
            VALUES(#{orderId}, #{subOrderId}, #{shopId}, #{orderItemId}, #{spuId}, #{categoryId},
                   #{ruleId}, #{ruleName}, #{rate}, #{baseAmount}, #{commissionAmount},
                   #{refundedBaseAmount}, #{refundedCommissionAmount}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertCommission(OrderCommission commission);

    @Select("SELECT * FROM order_commission WHERE order_item_id = #{orderItemId}")
    OrderCommission findCommissionByItem(Long orderItemId);

    @Select("SELECT * FROM order_commission WHERE sub_order_id = #{subId}")
    List<OrderCommission> listCommissionBySub(Long subId);

    @Select("SELECT * FROM order_commission WHERE order_id = #{orderId}")
    List<OrderCommission> listCommissionByOrder(Long orderId);

    @Update("""
            UPDATE order_commission
            SET refunded_base_amount = #{refundedBase}, refunded_commission_amount = #{refundedCommission},
                status = #{status}
            WHERE id = #{id}
            """)
    int updateCommissionRefund(@Param("id") Long id,
                               @Param("refundedBase") BigDecimal refundedBase,
                               @Param("refundedCommission") BigDecimal refundedCommission,
                               @Param("status") String status);

    @Update("""
            UPDATE order_commission
            SET status = #{status}
            WHERE sub_order_id = #{subId} AND status <> 'WAIVED'
            """)
    int markCommissionStatusBySub(@Param("subId") Long subId, @Param("status") String status);

    // ---------------- 商家账户 ----------------

    @Insert("INSERT IGNORE INTO merchant_account(shop_id, shop_name) VALUES(#{shopId}, #{shopName})")
    int ensureAccount(@Param("shopId") Long shopId, @Param("shopName") String shopName);

    @Select("SELECT * FROM merchant_account WHERE shop_id = #{shopId}")
    MerchantAccount findAccount(Long shopId);

    @Select("SELECT * FROM merchant_account WHERE shop_id = #{shopId} FOR UPDATE")
    MerchantAccount lockAccount(Long shopId);

    @Update("""
            UPDATE merchant_account
            SET available_balance = #{available}, frozen_balance = #{frozen},
                total_income = #{totalIncome}, total_withdrawn = #{totalWithdrawn}
            WHERE id = #{id}
            """)
    int updateAccount(@Param("id") Long id,
                      @Param("available") BigDecimal available,
                      @Param("frozen") BigDecimal frozen,
                      @Param("totalIncome") BigDecimal totalIncome,
                      @Param("totalWithdrawn") BigDecimal totalWithdrawn);

    // ---------------- 结算单 ----------------

    @Insert("""
            INSERT INTO merchant_settlement(settlement_no, order_id, order_no, sub_order_id, sub_order_no,
                                            shop_id, shop_name, goods_amount, freight_amount, refunded_amount,
                                            commission_amount, settle_amount, status, remark)
            VALUES(#{settlementNo}, #{orderId}, #{orderNo}, #{subOrderId}, #{subOrderNo},
                   #{shopId}, #{shopName}, #{goodsAmount}, #{freightAmount}, #{refundedAmount},
                   #{commissionAmount}, #{settleAmount}, #{status}, #{remark})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertSettlement(MerchantSettlement settlement);

    @Select("SELECT * FROM merchant_settlement WHERE sub_order_id = #{subId}")
    MerchantSettlement findSettlementBySub(Long subId);

    @Select("SELECT * FROM merchant_settlement WHERE id = #{id}")
    MerchantSettlement findSettlementById(Long id);

    @Select("SELECT * FROM merchant_settlement WHERE id = #{id} FOR UPDATE")
    MerchantSettlement lockSettlement(Long id);

    @Update("""
            UPDATE merchant_settlement
            SET goods_amount = #{goodsAmount}, freight_amount = #{freightAmount}, refunded_amount = #{refundedAmount},
                commission_amount = #{commissionAmount}, settle_amount = #{settleAmount},
                status = #{status}, remark = #{remark}
            WHERE id = #{id}
            """)
    int updateSettlementAmounts(@Param("id") Long id,
                                @Param("goodsAmount") BigDecimal goodsAmount,
                                @Param("freightAmount") BigDecimal freightAmount,
                                @Param("refundedAmount") BigDecimal refundedAmount,
                                @Param("commissionAmount") BigDecimal commissionAmount,
                                @Param("settleAmount") BigDecimal settleAmount,
                                @Param("status") String status,
                                @Param("remark") String remark);

    @Update("""
            UPDATE merchant_settlement
            SET status = 'SETTLED', settled_at = #{now}, settled_by = #{settledBy}
            WHERE id = #{id} AND status IN ('PENDING','FROZEN')
            """)
    int markSettlementSettled(@Param("id") Long id,
                              @Param("settledBy") Long settledBy,
                              @Param("now") LocalDateTime now);

    // ---------------- 提现 ----------------

    @Insert("""
            INSERT INTO withdrawal_request(withdrawal_no, shop_id, shop_name, amount, account_name,
                                           bank_name, account_no, status, applied_by, remark,
                                           auto_approved, risk_reason)
            VALUES(#{withdrawalNo}, #{shopId}, #{shopName}, #{amount}, #{accountName},
                   #{bankName}, #{accountNo}, #{status}, #{appliedBy}, #{remark},
                   #{autoApproved}, #{riskReason})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertWithdrawal(WithdrawalRequest w);

    @Select("SELECT * FROM withdrawal_request WHERE id = #{id} FOR UPDATE")
    WithdrawalRequest lockWithdrawal(Long id);

    @Update("""
            UPDATE withdrawal_request
            SET status = 'PAYABLE', reviewed_by = #{reviewedBy}, reviewed_at = #{now}
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int markWithdrawalReviewed(@Param("id") Long id, @Param("reviewedBy") Long reviewedBy,
                               @Param("now") LocalDateTime now);

    @Update("""
            UPDATE withdrawal_request
            SET status = 'PAID', reviewed_by = COALESCE(reviewed_by, #{reviewedBy}),
                reviewed_at = COALESCE(reviewed_at, #{now}), paid_at = #{now}, payout_voucher = #{voucher}
            WHERE id = #{id} AND status = 'PAYABLE'
            """)
    int markWithdrawalPaid(@Param("id") Long id, @Param("reviewedBy") Long reviewedBy,
                           @Param("voucher") String voucher, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE withdrawal_request
            SET status = 'REJECTED', reject_reason = #{reason}, reviewed_by = #{reviewedBy}, reviewed_at = #{now}
            WHERE id = #{id} AND status IN ('PENDING','PAYABLE')
            """)
    int markWithdrawalRejected(@Param("id") Long id, @Param("reviewedBy") Long reviewedBy,
                               @Param("reason") String reason, @Param("now") LocalDateTime now);

    // ---------------- 资金流水 ----------------

    @Insert("""
            INSERT INTO fund_ledger(ledger_no, shop_id, type, amount, available_change, frozen_change,
                                    available_after, frozen_after, biz_type, biz_id, biz_no,
                                    operator_type, operator_id, remark)
            VALUES(#{ledgerNo}, #{shopId}, #{type}, #{amount}, #{availableChange}, #{frozenChange},
                   #{availableAfter}, #{frozenAfter}, #{bizType}, #{bizId}, #{bizNo},
                   #{operatorType}, #{operatorId}, #{remark})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertLedger(FundLedger ledger);

    // ---------------- 对账 ----------------

    @Insert("""
            INSERT INTO finance_reconciliation(recon_no, period_start, period_end, paid_amount, refunded_amount,
                                               net_collected, commission_amount, settlement_total, unsettled_amount,
                                               settled_amount, pending_settlement_amount, withdrawal_amount,
                                               check_diff, status, detail_json, created_by)
            VALUES(#{reconNo}, #{periodStart}, #{periodEnd}, #{paidAmount}, #{refundedAmount},
                   #{netCollected}, #{commissionAmount}, #{settlementTotal}, #{unsettledAmount},
                   #{settledAmount}, #{pendingSettlementAmount}, #{withdrawalAmount},
                   #{checkDiff}, #{status}, #{detailJson}, #{createdBy})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertReconciliation(FinanceReconciliation reconciliation);
}