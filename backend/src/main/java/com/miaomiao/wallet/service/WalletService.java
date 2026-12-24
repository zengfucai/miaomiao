package com.miaomiao.wallet.service;

import com.miaomiao.audit.service.AuditService;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.common.WebUtils;
import com.miaomiao.config.PlatformConfigService;
import com.miaomiao.operation.service.OperationService;
import com.miaomiao.user.entity.SysUser;
import com.miaomiao.user.mapper.RoleMapper;
import com.miaomiao.user.mapper.UserMapper;
import com.miaomiao.wallet.entity.RechargeOrder;
import com.miaomiao.wallet.entity.UserWallet;
import com.miaomiao.wallet.entity.WalletRecord;
import com.miaomiao.wallet.mapper.WalletMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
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
    /** 同一用户最多同时持有的待转账/待审核充值单数量 */
    public static final int MAX_ACTIVE_RECHARGES_PER_USER = 3;
    /** 待转账充值单超过 24 小时未提交转账，查询时自动判定过期取消 */
    public static final int RECHARGE_EXPIRE_HOURS = 24;
    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** 用户填写的转账时间按中国本地时区理解；服务器可能运行在 UTC */
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final WalletMapper walletMapper;
    private final OperationService operationService;
    private final RoleMapper roleMapper;
    private final AuditService auditService;
    private final UserMapper userMapper;
    private final BCryptPasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;
    private final PlatformConfigService platformConfigService;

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
        expireForUser(userId);
        if (walletMapper.countActiveRecharges(userId) >= MAX_ACTIVE_RECHARGES_PER_USER) {
            throw new BusinessException("您已有 " + MAX_ACTIVE_RECHARGES_PER_USER + " 笔待转账/待审核充值单，请先完成或取消后再发起新的充值");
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
     * 用户点击「我已转账」：填写实际转账金额、时间、付款账户与转账凭证，待转账 → 待审核。
     * 超过 24 小时未转账的充值单自动取消，不能提交。
     */
    @Transactional
    public RechargeOrder confirmTransfer(Long userId, Long rechargeId, BigDecimal transferAmount, String transferTimeStr,
                                         String transferRemark, String transferAccount, String proofImageUrl) {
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
        if (order.getAmount() != null && amt.compareTo(order.getAmount()) != 0) {
            throw new BusinessException(409, "实际转账金额 ¥" + fmt(amt) + " 与充值申请金额 ¥" + fmt(order.getAmount())
                    + " 不一致，请核对收款账户和金额后重新转账；只认实际到账记录");
        }
        String remark = transferRemark == null ? "" : transferRemark.trim();
        if (remark.length() < 4 || remark.length() > 100) {
            throw new BusinessException("请填写 4~100 个字符的转账备注/流水号（银行凭证上的备注或流水号，每笔转账只能核销一次）");
        }
        String account = transferAccount == null ? "" : transferAccount.trim();
        if (account.length() < 4 || account.length() > 60) {
            throw new BusinessException("请填写付款账户名或银行卡尾号（4~60 个字符），用于核对到账记录");
        }
        String proof = proofImageUrl == null ? "" : proofImageUrl.trim();
        if (!(proof.startsWith("/api/files/") || proof.startsWith("http://") || proof.startsWith("https://"))
                || proof.contains("[object")) {
            throw new BusinessException("请上传转账凭证截图（银行/支付平台转账成功页面），仅接受已上传的图片地址");
        }
        RechargeOrder dup = walletMapper.findRechargeByTransferRemark(remark);
        if (dup != null && !dup.getId().equals(rechargeId)) {
            throw new BusinessException(409, "该转账备注/流水号已被充值单 " + dup.getRechargeNo() + " 使用，同一笔转账不能重复核销");
        }
        if (walletMapper.countWaitingReviewRecharges(userId) >= MAX_ACTIVE_RECHARGES_PER_USER) {
            throw new BusinessException("您已有 " + MAX_ACTIVE_RECHARGES_PER_USER + " 笔待审核充值单，请等待审核后再提交");
        }
        LocalDateTime transferTime = parseTransferTime(transferTimeStr);
        LocalDateTime now = LocalDateTime.now(BUSINESS_ZONE);
        if (transferTime.isAfter(now.plusMinutes(5))) {
            throw new BusinessException("转账时间不能晚于当前时间");
        }
        // recharge_order.created_at 由数据库按 Asia/Shanghai 业务时间写入，直接作为业务时间比较
        LocalDateTime createdAt = order.getCreatedAt();
        if (createdAt != null && transferTime.isBefore(createdAt.minusMinutes(5))) {
            throw new BusinessException("转账时间不能早于充值单创建时间");
        }
        try {
            if (walletMapper.confirmTransfer(rechargeId, userId, amt, transferTime, remark, account, proof) != 1) {
                throw new BusinessException(409, "充值单状态已变更，请刷新后重试");
            }
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "该转账备注/流水号已被其它充值单使用，同一笔转账不能重复核销");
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
     * 审核通过：待审核 → 已通过。按管理员填写的实际批准金额入账（不再强制等于申请金额）。
     * 校验转账备注单号唯一核销；大额充值需超级管理员二次确认。
     */
    @Transactional
    public RechargeOrder approve(Long adminId, Long rechargeId, BigDecimal approvedAmount, Boolean confirmLarge,
                                 String reviewRemark, String adminPassword) {
        return approveInternal(adminId, rechargeId, approvedAmount, confirmLarge, reviewRemark, adminPassword);
    }

    private RechargeOrder approveInternal(Long adminId, Long rechargeId, BigDecimal approvedAmount,
                                          Boolean confirmLarge, String reviewRemark, String adminPassword) {
        RechargeOrder order = lockForReview(rechargeId);
        if (order.getTransferRemark() == null || order.getTransferRemark().isBlank()) {
            throw new BusinessException(409, "该充值单未填写转账备注/流水号，无法核销；请驳回并让用户重新提交转账信息");
        }
        RechargeOrder dup = walletMapper.findRechargeByTransferRemark(order.getTransferRemark());
        if (dup != null && !dup.getId().equals(order.getId())) {
            throw new BusinessException(409, "转账备注/流水号已被其它充值单使用，同一笔转账不能重复核销");
        }
        BigDecimal amt = approvedAmount == null ? order.getTransferAmount() : normalizeAmount(approvedAmount, "实际批准金额");
        if (amt == null || amt.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("请填写大于 0 的实际批准金额");
        }
        if (amt.compareTo(MAX_RECHARGE_AMOUNT) > 0) {
            throw new BusinessException("实际批准金额不能超过 ¥" + MAX_RECHARGE_AMOUNT.toPlainString());
        }
        BigDecimal transferForLimit = order.getTransferAmount() == null ? BigDecimal.ZERO : order.getTransferAmount();
        if (transferForLimit.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("该充值单未填写转账金额，无法审核");
        }
        if (amt.compareTo(transferForLimit) > 0) {
            throw new BusinessException("批准金额不能超过用户实际转账金额 ¥" + fmt(transferForLimit));
        }
        if ("FIRST_APPROVED".equals(order.getStatus())) {
            BigDecimal locked = order.getFirstApprovedAmount();
            if (locked == null || locked.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException(409, "首审批准金额缺失，请驳回后重新提交首审");
            }
            if (approvedAmount == null) {
                amt = locked;
            } else if (amt.compareTo(locked) != 0) {
                throw new BusinessException("终审批准金额已按首审锁定为 ¥" + fmt(locked) + "，不能修改；如需改金额请驳回后重新提交首审");
            }
        }

        BigDecimal requested = order.getAmount() == null ? BigDecimal.ZERO : order.getAmount();
        BigDecimal transfer = order.getTransferAmount() == null ? BigDecimal.ZERO : order.getTransferAmount();
        boolean large = requested.compareTo(platformConfigService.getDecimal(PlatformConfigService.WALLET_LARGE_RECHARGE_THRESHOLD, "500.00")) >= 0
                || transfer.compareTo(platformConfigService.getDecimal(PlatformConfigService.WALLET_LARGE_RECHARGE_THRESHOLD, "500.00")) >= 0
                || amt.compareTo(platformConfigService.getDecimal(PlatformConfigService.WALLET_LARGE_RECHARGE_THRESHOLD, "500.00")) >= 0;
        boolean superAdmin = isSuperAdmin(adminId);
        if (large && !Boolean.TRUE.equals(confirmLarge)) {
            throw new BusinessException(409, "大额充值（≥¥" + platformConfigService.getDecimal(PlatformConfigService.WALLET_LARGE_RECHARGE_THRESHOLD, "500.00").toPlainString() + "）需二次确认后才能审核");
        }
        String remark = reviewRemark == null ? null : reviewRemark.trim();
        if (remark != null && remark.length() > 200) remark = remark.substring(0, 200);
        LocalDateTime now = LocalDateTime.now();
        if (large && "WAITING_REVIEW".equals(order.getStatus())) {
            // 双人复核第一步：记录首审管理员（财务或超管均可），不立即入账
            if (walletMapper.firstReview(rechargeId, adminId, now, amt, remark) != 1) {
                throw new BusinessException(409, "该充值单已处理，请勿重复审核");
            }
            auditService.record("RECHARGE_FIRST_REVIEW", "RECHARGE", rechargeId,
                    "rechargeNo=" + order.getRechargeNo() + ", firstReviewer=" + adminId + ", approver=" + adminId,
                    WebUtils.currentIp());
            RechargeOrder first = walletMapper.findRechargeById(rechargeId);
            first.setReviewRemark("已由管理员 #" + adminId + " 首审，待终审（单超管站点由本人输入密码二次确认）");
            return first;
        }
        boolean sameAdminConfirmed = false;
        if (large && "FIRST_APPROVED".equals(order.getStatus())) {
            BigDecimal firstAmount = order.getFirstApprovedAmount();
            if (firstAmount != null && amt.compareTo(firstAmount) != 0) {
                throw new BusinessException("终审批准金额与首审不一致（首审 ¥" + fmt(firstAmount)
                        + "，本次 ¥" + fmt(amt) + "），请驳回后重新提交首审");
            }
            if (!superAdmin) {
                throw new BusinessException(403, "大额充值终审必须由超级管理员完成");
            }
            if (order.getFirstReviewer() != null && order.getFirstReviewer().equals(adminId)) {
                // 站点只有一名超管时不能卡死：允许同一超管输入本人密码二次确认后终审
                boolean onlyOneSuperAdmin = roleMapper.countUsersByRoleCode("SUPER_ADMIN") <= 1;
                if (!onlyOneSuperAdmin) {
                    throw new BusinessException(403, "大额充值需双人复核，终审人不能与首审人相同");
                }
                if (adminPassword == null || adminPassword.isBlank()) {
                    throw new BusinessException(403, "本站仅一名超级管理员，请输入当前账号密码完成二次确认后终审");
                }
                SysUser operator = userMapper.findById(adminId);
                if (operator == null || !passwordEncoder.matches(adminPassword, operator.getPassword())) {
                    throw new BusinessException(403, "密码不正确，无法完成大额充值终审");
                }
                sameAdminConfirmed = true;
            }
        }
        if (walletMapper.finalReview(rechargeId, adminId, now, amt, remark) != 1) {
            throw new BusinessException(409, "该充值单已处理，请勿重复审核");
        }
        ensureAndGet(order.getUserId());
        walletMapper.credit(order.getUserId(), amt);
        UserWallet after = walletMapper.findByUserId(order.getUserId());
        BigDecimal balanceAfter = after != null ? after.getBalance() : amt;

        WalletRecord record = new WalletRecord();
        record.setUserId(order.getUserId());
        record.setType("RECHARGE");
        record.setAmount(amt);
        record.setBalanceAfter(balanceAfter);
        record.setRelatedNo(order.getRechargeNo());
        record.setRemark("充值到账（审核通过，申请 ¥" + fmt(requested) + "，批准 ¥" + fmt(amt)
                + (remark == null || remark.isBlank() ? "" : "；" + remark) + "）");
        walletMapper.insertRecord(record);

        auditService.record("RECHARGE_APPROVE", "RECHARGE", rechargeId,
                " rechargeNo=" + order.getRechargeNo() + ", finalReviewer=" + adminId
                        + ", firstReviewer=" + order.getFirstReviewer() + ", requested=" + fmt(requested)
                        + ", transfer=" + fmt(order.getTransferAmount()) + ", approved=" + fmt(amt)
                        + ", remark=" + order.getTransferRemark()
                        + (Boolean.TRUE.equals(confirmLarge) ? ", largeConfirmed=true" : "")
                        + (sameAdminConfirmed ? ", sameAdminConfirmed=true" : ""),
                WebUtils.currentIp());
        notify(order.getUserId(), "WALLET", "喵币充值到账",
                "充值单 " + order.getRechargeNo() + " 审核通过，按实际到账 ¥" + fmt(amt)
                        + " 批准，已到账，当前余额 ¥" + fmt(balanceAfter), rechargeId);
        return walletMapper.findRechargeById(rechargeId);
    }

    /** 批量审核通过：逐单校验并记录成功/失败原因，全部结果返回给前端 */
    @Transactional
    public Map<String, Object> batchApprove(Long adminId, List<Map<String, Object>> items, Boolean confirmLarge, String reviewRemark) {
        if (items == null || items.isEmpty()) {
            throw new BusinessException("请选择要审核的充值单");
        }
        if (items.size() > 50) {
            throw new BusinessException("单次批量审核最多 50 笔");
        }
        int success = 0;
        List<Map<String, Object>> results = new java.util.ArrayList<>();
        for (Map<String, Object> item : items) {
            Map<String, Object> r = new LinkedHashMap<>();
            Long id = null;
            try {
                if (item == null || item.get("id") == null) throw new BusinessException("缺少充值单 ID");
                id = Long.valueOf(item.get("id").toString());
                RechargeOrder batchOrder = walletMapper.findRechargeById(id);
                if (batchOrder != null) {
                    BigDecimal req = batchOrder.getAmount() == null ? BigDecimal.ZERO : batchOrder.getAmount();
                    BigDecimal tr = batchOrder.getTransferAmount() == null ? BigDecimal.ZERO : batchOrder.getTransferAmount();
                    if (req.compareTo(platformConfigService.getDecimal(PlatformConfigService.WALLET_LARGE_RECHARGE_THRESHOLD, "500.00")) >= 0 || tr.compareTo(platformConfigService.getDecimal(PlatformConfigService.WALLET_LARGE_RECHARGE_THRESHOLD, "500.00")) >= 0) {
                        throw new BusinessException("大额充值单需单独首审+终审，不能批量审核");
                    }
                }
                BigDecimal amount = null;
                if (item.get("approvedAmount") != null && !item.get("approvedAmount").toString().isBlank()) {
                    amount = new BigDecimal(item.get("approvedAmount").toString());
                    if (amount.compareTo(platformConfigService.getDecimal(PlatformConfigService.WALLET_LARGE_RECHARGE_THRESHOLD, "500.00")) >= 0) {
                        throw new BusinessException("批准金额达到大额线，需单独首审+终审，不能批量审核");
                    }
                }
                approveInternal(adminId, id, amount, confirmLarge, reviewRemark, null);
                success++;
                r.put("id", id);
                r.put("success", true);
            } catch (Exception e) {
                r.put("id", id);
                r.put("success", false);
                r.put("message", e.getMessage());
            }
            results.add(r);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", items.size());
        out.put("success", success);
        out.put("failed", items.size() - success);
        out.put("results", results);
        return out;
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
        auditService.record("RECHARGE_REJECT", "RECHARGE", rechargeId,
                " rechargeNo=" + order.getRechargeNo() + ", reason=" + r, WebUtils.currentIp());
        return walletMapper.findRechargeById(rechargeId);
    }

    private void doReject(Long adminId, RechargeOrder order, String reason) {
        LocalDateTime now = LocalDateTime.now();
        if (walletMapper.review(order.getId(), "REJECTED", adminId, now, reason, null, null) != 1) {
            throw new BusinessException(409, "该充值单已处理，请勿重复审核");
        }
        // 释放转账流水号，允许用户用同一笔转账重新提交（历史驳回单保留可追溯后缀）
        try {
            jdbcTemplate.update("UPDATE recharge_order SET transfer_remark = CONCAT(transfer_remark, '#REJ', id) WHERE id = ?",
                    order.getId());
        } catch (Exception ignored) { }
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
        if (!"WAITING_REVIEW".equals(order.getStatus()) && !"FIRST_APPROVED".equals(order.getStatus())) {
            throw new BusinessException(409, "该充值单已处理（当前状态：" + statusText(order.getStatus()) + "），请勿重复审核");
        }
        return order;
    }

    // ==================================================================
    // 超级管理员：喵币账户查询 / 人工增减
    // ==================================================================

    public PageResult<Map<String, Object>> adminListWallets(String keyword, int page, int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        String kw = keyword == null ? null : keyword.trim();
        if (kw != null && kw.isEmpty()) kw = null;
        long total = walletMapper.adminCountWallets(kw);
        List<Map<String, Object>> list = walletMapper.adminListWallets(kw, (p - 1) * s, s);
        return new PageResult<>(list, total, p, s);
    }

    public PageResult<WalletRecord> adminListUserRecords(Long userId, String type, int page, int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        String t = type == null ? null : type.trim().toUpperCase();
        if (t != null && (t.isEmpty() || "ALL".equals(t))) t = null;
        long total = walletMapper.adminCountUserRecords(userId, t);
        List<WalletRecord> list = walletMapper.adminListUserRecords(userId, t, (p - 1) * s, s);
        return new PageResult<>(list, total, p, s);
    }

    /** 人工增减喵币（补单/补偿/扣回）：必须填写原因，记钱包流水 + 操作日志 + 用户通知 */
    @Transactional
    public Map<String, Object> adjustBalance(Long adminId, Long userId, BigDecimal amount, String direction, String reason) {
        if (!isSuperAdmin(adminId)) {
            throw new BusinessException(403, "只有超级管理员可以人工增减喵币");
        }
        BigDecimal amt = normalizeAmount(amount, "调整金额");
        if (amt == null || amt.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("调整金额必须大于 0");
        }
        BigDecimal adjustLimit = new BigDecimal("5000.00");
        if (amt.compareTo(adjustLimit) > 0) {
            throw new BusinessException("单次人工调整金额不能超过 ¥" + adjustLimit.toPlainString() + "，超过限额请分笔或走财务对账");
        }
        String dir = direction == null ? "" : direction.trim().toUpperCase();
        if (!"ADD".equals(dir) && !"DEDUCT".equals(dir)) {
            throw new BusinessException("调整方向只能为 ADD（增加）或 DEDUCT（扣减）");
        }
        String r = reason == null ? "" : reason.trim();
        if (r.length() < 2 || r.length() > 200) {
            throw new BusinessException("请填写 2~200 个字符的调整原因");
        }
        if (roleMapper.countUserRole(userId, "SUPER_ADMIN") > 0 && "DEDUCT".equals(dir)) {
            throw new BusinessException("不能扣减超级管理员账号的喵币");
        }
        walletMapper.ensureWallet(userId);
        UserWallet wallet = walletMapper.findByUserIdForUpdate(userId);
        if (wallet == null) {
            throw new BusinessException(409, "钱包账户不存在，请刷新后重试");
        }
        BigDecimal balanceBefore = wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
        BigDecimal balanceAfter;
        if ("ADD".equals(dir)) {
            walletMapper.credit(userId, amt);
            balanceAfter = balanceBefore.add(amt);
        } else {
            if (balanceBefore.compareTo(amt) < 0) {
                throw new BusinessException(409, "余额不足，当前余额 ¥" + fmt(balanceBefore) + "，无法扣减 ¥" + fmt(amt));
            }
            int version = wallet.getVersion() == null ? 0 : wallet.getVersion();
            if (walletMapper.deduct(userId, amt, version) != 1) {
                throw new BusinessException(409, "账户余额已变动，请刷新后重试");
            }
            balanceAfter = balanceBefore.subtract(amt);
        }
        UserWallet latest = walletMapper.findByUserId(userId);
        if (latest != null && latest.getBalance() != null) balanceAfter = latest.getBalance();

        String relatedNo = "ADJ" + LocalDateTime.now().format(NO_FMT)
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10_000));
        WalletRecord record = new WalletRecord();
        record.setUserId(userId);
        record.setType("ADD".equals(dir) ? "ADJUST_ADD" : "ADJUST_DEDUCT");
        record.setAmount(amt);
        record.setBalanceAfter(balanceAfter);
        record.setRelatedNo(relatedNo);
        record.setRemark("管理员" + ("ADD".equals(dir) ? "增加" : "扣减") + "：" + r);
        walletMapper.insertRecord(record);

        auditService.record("WALLET_ADJUST", "USER", userId,
                "direction=" + dir + ", amount=" + fmt(amt) + ", balanceAfter=" + fmt(balanceAfter)
                        + ", reason=" + r + ", relatedNo=" + relatedNo, WebUtils.currentIp(),
                "balance=" + fmt(balanceBefore), "balance=" + fmt(balanceAfter));
        notify(userId, "WALLET", "喵币账户变动通知",
                "管理员已为您" + ("ADD".equals(dir) ? "增加" : "扣减") + " ¥" + fmt(amt)
                        + " 喵币，原因：" + r + "，当前余额 ¥" + fmt(balanceAfter), null);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("recordId", record.getId());
        out.put("relatedNo", relatedNo);
        out.put("direction", dir);
        out.put("amount", amt);
        out.put("balanceBefore", balanceBefore);
        out.put("balanceAfter", balanceAfter);
        return out;
    }

    private boolean isSuperAdmin(Long userId) {
        return userId != null && roleMapper.countUserRole(userId, "SUPER_ADMIN") > 0;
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
            case "FIRST_APPROVED" -> "待终审";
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