package com.miaomiao.wallet.service;

import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.operation.service.OperationService;
import com.miaomiao.wallet.entity.RechargeOrder;
import com.miaomiao.wallet.entity.UserWallet;
import com.miaomiao.wallet.entity.WalletRecord;
import com.miaomiao.wallet.mapper.WalletMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 喵币钱包服务：余额、充值单（待转账 → 待审核 → 通过/驳回/已取消）、流水、消费扣款、退款入账。
 * 金额统一 DECIMAL(14,2)，1 喵币 = 1 元。
 * 安全约定：user_id 由 Controller 从登录态传入，金额以数据库订单/充值单为准。
 */
@Service
@RequiredArgsConstructor
public class WalletService {

    public static final BigDecimal MAX_RECHARGE_AMOUNT = new BigDecimal("50000.00");
    /** 待转账充值单超过 24 小时未提交转账，查询时自动判定过期取消 */
    public static final int RECHARGE_EXPIRE_HOURS = 24;
    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** 用户填写的转账时间按中国本地时区理解；服务器可能运行在 UTC */
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final WalletMapper walletMapper;
    private final OperationService operationService;

    // ==================================================================
    // 用户端：钱包概览 / 流水 / 充值
    // ==================================================================

    @Transactional
    public Map<String, Object> overview(Long userId) {
        UserWallet wallet = ensureAndGet(userId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userId", userId);
        m.put("balance", wallet.getBalance());
        m.put("version", wallet.getVersion());
        m.put("totalRecharge", walletMapper.sumByType(userId, "RECHARGE"));
        m.put("totalConsume", walletMapper.sumByType(userId, "CONSUME"));
        m.put("totalRefund", walletMapper.sumByType(userId, "REFUND"));
        m.put("rateText", "1 喵币 = 1 元");
        return m;
    }

    public PageResult<WalletRecord> listRecords(Long userId, String type, int page, int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        String t = type == null ? null : type.trim().toUpperCase();
        if (t != null && (t.isEmpty() || "ALL".equals(t))) t = null;
        long total = walletMapper.countRecords(userId, t);
        List<WalletRecord> list = walletMapper.listRecords(userId, t, (p - 1) * s, s);
        return new PageResult<>(list, total, p, s);
    }

    @Transactional
    public RechargeOrder createRecharge(Long userId, BigDecimal amount) {
        BigDecimal amt = normalizeAmount(amount, "充值金额");
        if (amt.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("充值金额必须大于 0");
        }
        if (amt.compareTo(MAX_RECHARGE_AMOUNT) > 0) {
            throw new BusinessException("单笔充值金额不能超过 ¥" + MAX_RECHARGE_AMOUNT.toPlainString());
        }
        RechargeOrder order = new RechargeOrder();
        order.setRechargeNo(generateRechargeNo());
        order.setUserId(userId);
        order.setAmount(amt);
        order.setStatus("PENDING_TRANSFER");
        walletMapper.insertRecharge(order);
        return walletMapper.findRechargeById(order.getId());
    }

    @Transactional
    public List<RechargeOrder> listMyRecharges(Long userId, int page, int size) {
        expireForUser(userId);
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        return walletMapper.listMyRecharges(userId, (p - 1) * s, s);
    }

    @Transactional
    public long countMyRecharges(Long userId) {
        expireForUser(userId);
        return walletMapper.countMyRecharges(userId);
    }

    /**
     * 用户点击「我已转账」：填写实际转账金额与时间，待转账 → 待审核。
     * 超过 24 小时未转账的充值单自动取消，不能提交。
     */
    @Transactional
    public RechargeOrder confirmTransfer(Long userId, Long rechargeId, BigDecimal transferAmount, String transferTimeStr) {
        expireForUser(userId);
        RechargeOrder order = walletMapper.findOwnedRecharge(rechargeId, userId);
        if (order == null) {
            throw new BusinessException(404, "充值单不存在");
        }
        if ("WAITING_REVIEW".equals(order.getStatus())) {
            return order;
        }
        if ("CANCELLED".equals(order.getStatus())) {
            throw new BusinessException(409, "该充值单已取消（超过 " + RECHARGE_EXPIRE_HOURS + " 小时未转账或已手动取消），请重新发起充值");
        }
        if (!"PENDING_TRANSFER".equals(order.getStatus())) {
            throw new BusinessException(409, "该充值单当前状态为「" + statusText(order.getStatus()) + "」，无需重复提交");
        }
        if (isExpired(order, LocalDateTime.now())) {
            expireForUser(userId);
            throw new BusinessException(409, "已超过 " + RECHARGE_EXPIRE_HOURS + " 小时未转账，充值单已自动取消，请重新发起充值");
        }

        BigDecimal amt = normalizeAmount(transferAmount, "实际转账金额");
        if (amt.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("实际转账金额必须大于 0");
        }
        LocalDateTime transferTime = parseTransferTime(transferTimeStr);
        LocalDateTime now = LocalDateTime.now(BUSINESS_ZONE);
        if (transferTime.isAfter(now.plusMinutes(5))) {
            throw new BusinessException("转账时间不能晚于当前时间");
        }
        LocalDateTime createdAt = toBusinessTime(order.getCreatedAt());
        if (createdAt != null && transferTime.isBefore(createdAt.minusMinutes(5))) {
            throw new BusinessException("转账时间不能早于充值单创建时间");
        }
        if (walletMapper.confirmTransfer(rechargeId, userId, amt, transferTime) != 1) {
            throw new BusinessException(409, "充值单状态已变更，请刷新后重试");
        }
        return walletMapper.findRechargeById(rechargeId);
    }

    /** 用户取消待转账的充值单 */
    @Transactional
    public RechargeOrder cancelRecharge(Long userId, Long rechargeId) {
        expireForUser(userId);
        RechargeOrder order = walletMapper.findOwnedRecharge(rechargeId, userId);
        if (order == null) {
            throw new BusinessException(404, "充值单不存在");
        }
        if ("CANCELLED".equals(order.getStatus())) {
            return order;
        }
        if (!"PENDING_TRANSFER".equals(order.getStatus())) {
            throw new BusinessException(409, "只有待转账的充值单可以取消（当前状态：" + statusText(order.getStatus()) + "）");
        }
        if (walletMapper.cancelPending(rechargeId, userId, LocalDateTime.now()) != 1) {
            throw new BusinessException(409, "充值单状态已变更，请刷新后重试");
        }
        return walletMapper.findRechargeById(rechargeId);
    }

    // ==================================================================
    // 管理端：充值审核
    // ==================================================================

    @Transactional
    public PageResult<RechargeOrder> adminListRecharges(String status, int page, int size) {
        expireAll();
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        String st = status == null ? null : status.trim().toUpperCase();
        if (st != null && (st.isEmpty() || "ALL".equals(st))) st = null;
        long total = walletMapper.adminCountRecharges(st);
        List<RechargeOrder> list = walletMapper.adminListRecharges(st, (p - 1) * s, s);
        return new PageResult<>(list, total, p, s);
    }

    /**
     * 审核通过：待审核 → 已通过，喵币到账并记充值流水。
     * 实际转账金额与充值金额不一致时自动驳回并写驳回原因；已处理的单不能再审。
     */
    @Transactional
    public RechargeOrder approve(Long adminId, Long rechargeId) {
        RechargeOrder order = lockForReview(rechargeId);
        if (order.getTransferAmount() == null || order.getTransferAmount().compareTo(order.getAmount()) != 0) {
            String reason = order.getTransferAmount() == null
                    ? "未填写实际转账金额，审核驳回，请重新提交充值并填写实际转账金额与时间"
                    : "实际转账金额 ¥" + fmt(order.getTransferAmount()) + " 与充值金额 ¥" + fmt(order.getAmount())
                    + " 不一致，审核驳回，请核对后重新发起充值";
            doReject(adminId, order, reason);
            return walletMapper.findRechargeById(rechargeId);
        }
        LocalDateTime now = LocalDateTime.now();
        if (walletMapper.review(rechargeId, "APPROVED", adminId, now, null) != 1) {
            throw new BusinessException(409, "该充值单已处理，请勿重复审核");
        }
        UserWallet wallet = ensureAndGet(order.getUserId());
        walletMapper.credit(order.getUserId(), order.getAmount());
        UserWallet after = walletMapper.findByUserId(order.getUserId());
        BigDecimal balanceAfter = after != null ? after.getBalance() : safeAdd(wallet.getBalance(), order.getAmount());

        WalletRecord record = new WalletRecord();
        record.setUserId(order.getUserId());
        record.setType("RECHARGE");
        record.setAmount(order.getAmount());
        record.setBalanceAfter(balanceAfter);
        record.setRelatedNo(order.getRechargeNo());
        record.setRemark("充值到账（审核通过）");
        walletMapper.insertRecord(record);

        notify(order.getUserId(), "WALLET", "喵币充值到账",
                "充值单 " + order.getRechargeNo() + " 审核通过，¥" + fmt(order.getAmount())
                        + " 已到账，当前余额 ¥" + fmt(balanceAfter), rechargeId);
        return walletMapper.findRechargeById(rechargeId);
    }

    /** 审核驳回：待审核 → 已驳回，记录驳回原因（用户可见），不入账 */
    @Transactional
    public RechargeOrder reject(Long adminId, Long rechargeId, String reason) {
        String r = reason == null ? "" : reason.trim();
        if (r.length() < 2 || r.length() > 200) {
            throw new BusinessException("请填写 2~200 个字符的驳回原因");
        }
        RechargeOrder order = lockForReview(rechargeId);
        doReject(adminId, order, r);
        return walletMapper.findRechargeById(rechargeId);
    }

    private void doReject(Long adminId, RechargeOrder order, String reason) {
        LocalDateTime now = LocalDateTime.now();
        if (walletMapper.review(order.getId(), "REJECTED", adminId, now, reason) != 1) {
            throw new BusinessException(409, "该充值单已处理，请勿重复审核");
        }
        notify(order.getUserId(), "WALLET", "喵币充值被驳回",
                "充值单 " + order.getRechargeNo() + " 未通过审核：" + reason, order.getId());
    }

    private RechargeOrder lockForReview(Long rechargeId) {
        RechargeOrder order = walletMapper.findRechargeByIdForUpdate(rechargeId);
        if (order == null) {
            throw new BusinessException(404, "充值单不存在");
        }
        if ("CANCELLED".equals(order.getStatus())) {
            throw new BusinessException(409, "该充值单已取消，无法审核");
        }
        if (!"WAITING_REVIEW".equals(order.getStatus())) {
            throw new BusinessException(409, "该充值单已处理（当前状态：" + statusText(order.getStatus()) + "），请勿重复审核");
        }
        return order;
    }

    // ==================================================================
    // 支付 / 退款调用（与订单事务共用同一事务）
    // ==================================================================

    /**
     * 消费扣款：先按关联单号防重（userId + 单号 + CONSUME 唯一），再锁钱包行 → 校验余额 → 带版本条件扣减 → 写流水。
     */
    @Transactional
    public BigDecimal consume(Long userId, BigDecimal amount, String relatedNo, String remark) {
        BigDecimal amt = normalizeAmount(amount, "支付金额");
        if (amt.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("支付金额异常");
        }
        if (walletMapper.countRecordByRelated(relatedNo, "CONSUME") > 0) {
            throw new BusinessException(409, "订单已支付，请勿重复扣款");
        }
        walletMapper.ensureWallet(userId);
        UserWallet wallet = walletMapper.findByUserIdForUpdate(userId);
        if (wallet == null) {
            throw new BusinessException(409, "钱包账户不存在，请刷新后重试");
        }
        if (wallet.getBalance().compareTo(amt) < 0) {
            BigDecimal lack = amt.subtract(wallet.getBalance());
            throw new BusinessException(402, "喵币余额不足，还需 ¥" + fmt(lack) + "，请先充值");
        }
        int version = wallet.getVersion() == null ? 0 : wallet.getVersion();
        if (walletMapper.deduct(userId, amt, version) != 1) {
            throw new BusinessException(409, "账户余额已变动，请刷新后重试");
        }
        BigDecimal balanceAfter = wallet.getBalance().subtract(amt);
        WalletRecord record = new WalletRecord();
        record.setUserId(userId);
        record.setType("CONSUME");
        record.setAmount(amt);
        record.setBalanceAfter(balanceAfter);
        record.setRelatedNo(relatedNo);
        record.setRemark(remark);
        walletMapper.insertRecord(record);
        return balanceAfter;
    }

    /**
     * 售后退款/订单取消退款原路退回喵币钱包（仅喵币支付的订单，不退现金）。
     * 同一关联单号（退款单号/取消单号）只入账一次，由 countRecordByRelated + 唯一索引双重保证。
     */
    @Transactional
    public void refundForOrder(Long orderId, Long userId, BigDecimal amount, String refundKey, String remark) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) return;
        if (refundKey == null || refundKey.isBlank()) {
            throw new BusinessException("退款单号不能为空");
        }
        String method = walletMapper.findOrderPaymentMethod(orderId);
        if (!"WALLET".equals(method)) return;
        if (walletMapper.countRecordByRelated(refundKey, "REFUND") > 0) {
            return; // 已退过，幂等返回
        }

        walletMapper.ensureWallet(userId);
        walletMapper.findByUserIdForUpdate(userId);
        walletMapper.credit(userId, amount);
        UserWallet after = walletMapper.findByUserId(userId);
        WalletRecord record = new WalletRecord();
        record.setUserId(userId);
        record.setType("REFUND");
        record.setAmount(amount);
        record.setBalanceAfter(after != null ? after.getBalance() : amount);
        record.setRelatedNo(refundKey);
        record.setRemark(remark);
        walletMapper.insertRecord(record);
    }

    // ==================================================================
    // 过期处理
    // ==================================================================

    private void expireForUser(Long userId) {
        LocalDateTime now = LocalDateTime.now();
        walletMapper.expirePendingByUser(userId, now.minusHours(RECHARGE_EXPIRE_HOURS), now);
    }

    private void expireAll() {
        LocalDateTime now = LocalDateTime.now();
        walletMapper.expireAllPending(now.minusHours(RECHARGE_EXPIRE_HOURS), now);
    }

    private boolean isExpired(RechargeOrder order, LocalDateTime now) {
        return order.getCreatedAt() != null
                && order.getCreatedAt().isBefore(now.minusHours(RECHARGE_EXPIRE_HOURS));
    }

    /** 数据库中的创建时间按服务器默认时区写入，转成业务时区后与用户填写的转账时间比较 */
    private static LocalDateTime toBusinessTime(LocalDateTime serverTime) {
        if (serverTime == null) return null;
        return serverTime.atZone(ZoneId.systemDefault())
                .withZoneSameInstant(BUSINESS_ZONE)
                .toLocalDateTime();
    }

    // ==================================================================
    // 工具
    // ==================================================================

    private UserWallet ensureAndGet(Long userId) {
        walletMapper.ensureWallet(userId);
        UserWallet wallet = walletMapper.findByUserId(userId);
        if (wallet == null) {
            throw new BusinessException(500, "钱包初始化失败，请稍后重试");
        }
        return wallet;
    }

    private BigDecimal normalizeAmount(BigDecimal amount, String label) {
        if (amount == null) {
            throw new BusinessException("请填写" + label);
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new BusinessException(label + "最多保留两位小数");
        }
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private LocalDateTime parseTransferTime(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException("请填写实际转账时间");
        }
        String s = raw.trim();
        try {
            if (s.contains("T")) {
                return LocalDateTime.parse(s.length() > 19 ? s.substring(0, 19) : s);
            }
            if (s.length() == 16) s = s + ":00";
            return LocalDateTime.parse(s, TIME_FMT);
        } catch (DateTimeParseException e) {
            throw new BusinessException("转账时间格式不正确，应为 yyyy-MM-dd HH:mm:ss");
        }
    }

    private String generateRechargeNo() {
        for (int i = 0; i < 5; i++) {
            String no = "RC" + LocalDateTime.now().format(NO_FMT)
                    + String.format("%04d", ThreadLocalRandom.current().nextInt(10_000));
            if (walletMapper.findRechargeByNo(no) == null) return no;
        }
        throw new BusinessException(500, "充值单号生成失败，请重试");
    }

    private static String fmt(BigDecimal v) {
        return v == null ? "0.00" : v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static BigDecimal safeAdd(BigDecimal a, BigDecimal b) {
        return (a == null ? BigDecimal.ZERO : a).add(b == null ? BigDecimal.ZERO : b);
    }

    public static String statusText(String status) {
        if (status == null) return "-";
        return switch (status) {
            case "PENDING_TRANSFER" -> "待转账";
            case "WAITING_REVIEW" -> "待审核";
            case "APPROVED" -> "已通过";
            case "REJECTED" -> "已驳回";
            case "CANCELLED" -> "已取消";
            default -> status;
        };
    }

    private void notify(Long userId, String type, String title, String content, Long refId) {
        try {
            operationService.notify(userId, type, title, content, "WALLET", refId);
        } catch (Exception ignored) {
            // 通知失败不影响主流程
        }
    }
}