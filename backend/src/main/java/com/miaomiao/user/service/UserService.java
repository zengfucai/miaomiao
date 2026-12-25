package com.miaomiao.user.service;

import com.miaomiao.audit.service.AuditService;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.common.WebUtils;
import com.miaomiao.security.LoginUser;
import com.miaomiao.user.dto.LoginRequest;
import com.miaomiao.user.dto.PasswordChangeRequest;
import com.miaomiao.user.dto.ProfileRequest;
import com.miaomiao.user.dto.RegisterRequest;
import com.miaomiao.user.entity.SysLoginLog;
import com.miaomiao.invoice.service.InvoiceService;
import com.miaomiao.user.entity.SysRole;
import com.miaomiao.user.entity.SysUser;
import com.miaomiao.user.mapper.LoginLogMapper;
import com.miaomiao.user.mapper.RoleMapper;
import com.miaomiao.user.mapper.UserMapper;
import com.miaomiao.wallet.mapper.WalletMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class UserService {

    public static final String ROLE_BUYER = "BUYER";
    public static final String ROLE_MERCHANT = "MERCHANT";
    public static final String ROLE_SUPER_ADMIN = "SUPER_ADMIN";

    private final UserMapper userMapper;
    private final RoleMapper roleMapper;
    private final LoginLogMapper loginLogMapper;
    private final BCryptPasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final com.miaomiao.security.LoginRateLimiter loginRateLimiter;
    private final WalletMapper walletMapper;
    private final InvoiceService invoiceService;
    private final JdbcTemplate jdbcTemplate;
    private final com.miaomiao.security.SessionTokenService sessionTokenService;
    private final com.miaomiao.security.SessionRegistryService sessionRegistryService;

    // ------------------------------------------------------------------
    // 注册 / 登录
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> register(RegisterRequest req) {
        String username = req.getUsername().trim();
        if (userMapper.findByUsername(username) != null) {
            throw new BusinessException("用户名已存在");
        }
        String roleType = req.getRoleType() == null ? ROLE_BUYER : req.getRoleType().toUpperCase();
        if (!ROLE_BUYER.equals(roleType) && !ROLE_MERCHANT.equals(roleType)) {
            throw new BusinessException("注册身份只能是买家或商家");
        }

        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(req.getPassword()));
        user.setNickname(req.getNickname() == null || req.getNickname().isBlank()
                ? username : req.getNickname().trim());
        user.setPhone(blankToNull(req.getPhone()));
        user.setEmail(blankToNull(req.getEmail()));
        user.setStatus("NORMAL");
        userMapper.insert(user);
        // 新注册用户自动创建喵币钱包（余额 0）
        walletMapper.ensureWallet(user.getId());

        grantRole(user.getId(), ROLE_BUYER, "MEMBER");
        // 商家身份不随注册自动授予：仅提交入驻申请，审核通过后才授予 MERCHANT 角色
        // 新账号欢迎通知，便于用户第一时间找到消息中心
        jdbcTemplate.update("""
                INSERT INTO notification(user_id, type, title, content, biz_type, biz_id)
                VALUES(?, 'SYSTEM', '欢迎加入喵喵购物', '欢迎来到喵喵购物！完善收货地址后即可下单，遇到问题可随时联系客服。', 'SYSTEM', NULL)
                """, user.getId());

        Map<String, Object> data = new HashMap<>();
        data.put("userId", user.getId());
        data.put("username", user.getUsername());
        data.put("nickname", user.getNickname());
        data.put("roleType", roleType);
        return data;
    }

    public LoginUser login(LoginRequest req) {
        String username = req.getUsername().trim();
        loginRateLimiter.checkNotLocked(username);
        SysUser user = userMapper.findByUsername(username);
        String ip = WebUtils.currentIp();
        String ua = WebUtils.currentUserAgent();

        if (user == null || !passwordEncoder.matches(req.getPassword(), user.getPassword())) {
            loginRateLimiter.recordFailure(username);
            saveLoginLog(user == null ? null : user.getId(), username, ip, ua, false, "用户名或密码错误");
            throw new BusinessException("用户名或密码错误");
        }
        if (!"NORMAL".equals(user.getStatus())) {
            String reason = "CANCELLED".equals(user.getStatus()) ? "账号已注销" : "账号已被禁用";
            saveLoginLog(user.getId(), username, ip, ua, false, reason);
            throw new BusinessException("CANCELLED".equals(user.getStatus()) ? "账号已注销，如需恢复请联系平台" : "账号已被禁用，请联系平台");
        }
        loginRateLimiter.clear(username);
        saveLoginLog(user.getId(), username, ip, ua, true, null);
        return buildLoginUser(user.getId());
    }

    public LoginUser buildLoginUser(Long userId) {
        if (userId == null) {
            return null;
        }
        SysUser user = userMapper.findById(userId);
        if (user == null || !"NORMAL".equals(user.getStatus())) {
            return null;
        }
        LoginUser loginUser = new LoginUser();
        loginUser.setUserId(user.getId());
        loginUser.setUsername(user.getUsername());
        loginUser.setNickname(user.getNickname());
        loginUser.setStatus(user.getStatus());

        Set<String> roleCodes = roleMapper.findUserRoles(userId).stream()
                .map(SysRole::getCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        loginUser.setRoleCodes(roleCodes);

        Set<String> permissions = new TreeSet<>();
        permissions.addAll(roleMapper.findPlatformPermissionCodes(userId));
        permissions.addAll(roleMapper.findShopPermissionCodes(userId));
        loginUser.setPermissions(permissions);
        return loginUser;
    }

    public void grantRole(Long userId, String roleCode, String scopeType) {
        SysRole role = roleMapper.findByCode(roleCode);
        if (role == null) {
            throw new BusinessException("角色不存在: " + roleCode);
        }
        roleMapper.insertUserRole(userId, role.getId(), scopeType);
    }

    public boolean hasRole(Long userId, String roleCode) {
        return roleMapper.countUserRole(userId, roleCode) > 0;
    }

    private void saveLoginLog(Long userId, String username, String ip, String ua, boolean success, String reason) {
        SysLoginLog log = new SysLoginLog();
        log.setUserId(userId);
        log.setUsername(username);
        log.setIp(ip);
        log.setUserAgent(ua);
        log.setSuccess(success);
        log.setFailReason(reason);
        loginLogMapper.insert(log);
    }

    // ------------------------------------------------------------------
    // 个人信息
    // ------------------------------------------------------------------

    public SysUser getById(Long userId) {
        return userMapper.findById(userId);
    }

    public SysUser updateProfile(Long userId, ProfileRequest req) {
        SysUser user = userMapper.findById(userId);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        String nickname = req.getNickname() == null ? "" : req.getNickname().trim();
        if (nickname.isEmpty()) throw new BusinessException("昵称不能为空");
        if (nickname.length() > 20) throw new BusinessException("昵称不能超过 20 个字");
        user.setNickname(nickname);
        user.setPhone(blankToNull(req.getPhone()));
        user.setEmail(blankToNull(req.getEmail()));
        userMapper.updateProfile(user);
        return userMapper.findById(userId);
    }

    public void changePassword(Long userId, PasswordChangeRequest req) {
        SysUser user = userMapper.findById(userId);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        if (!passwordEncoder.matches(req.getOldPassword(), user.getPassword())) {
            throw new BusinessException("原密码不正确");
        }
        if (passwordEncoder.matches(req.getNewPassword(), user.getPassword())) {
            throw new BusinessException("新密码不能与原密码相同");
        }
        userMapper.updatePassword(userId, passwordEncoder.encode(req.getNewPassword()));
        sessionTokenService.revokeUserTokens(userId);
        sessionRegistryService.kickAllExcept(userId, "");
    }

    // ------------------------------------------------------------------
    // 平台用户管理
    // ------------------------------------------------------------------

    public PageResult<Map<String, Object>> searchUsers(String keyword, String status, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        List<SysUser> users = userMapper.search(keyword, status, (safePage - 1) * safeSize, safeSize);
        long total = userMapper.countSearch(keyword, status);
        List<Map<String, Object>> list = users.stream().map(u -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", u.getId());
            item.put("username", u.getUsername());
            item.put("nickname", u.getNickname());
            item.put("phone", maskPhone(u.getPhone()));
            item.put("email", maskEmail(u.getEmail()));
            item.put("status", u.getStatus());
            item.put("createdAt", u.getCreatedAt());
            item.put("roles", roleMapper.findUserRoles(u.getId()).stream()
                    .map(r -> Map.of("code", r.getCode(), "name", r.getName(), "scope", r.getScope()))
                    .toList());
            return item;
        }).toList();
        return new PageResult<>(list, total, safePage, safeSize);
    }

    public void updateStatus(Long operatorId, Long targetUserId, String status) {
        if (!"NORMAL".equals(status) && !"DISABLED".equals(status)) {
            throw new BusinessException("状态只能为 NORMAL 或 DISABLED");
        }
        if (operatorId.equals(targetUserId)) {
            throw new BusinessException("不能修改自己的账号状态");
        }
        SysUser target = userMapper.findById(targetUserId);
        if (target == null) {
            throw new BusinessException("用户不存在");
        }
        if (roleMapper.countUserRole(targetUserId, ROLE_SUPER_ADMIN) > 0 && "DISABLED".equals(status)) {
            throw new BusinessException("不能禁用超级管理员账号");
        }
        userMapper.updateStatus(targetUserId, status);
        auditService.record("USER_STATUS_UPDATE", "USER", targetUserId,
                "status=" + status, WebUtils.currentIp(), "status=" + target.getStatus(), "status=" + status);
    }

    public void assignPlatformRoles(Long operatorId, Long targetUserId, List<String> roleCodes) {
        requireSuperAdmin(operatorId, "只有超级管理员可以修改用户角色");
        SysUser target = userMapper.findById(targetUserId);
        if (target == null) {
            throw new BusinessException("用户不存在");
        }
        List<SysRole> platformRoles = roleMapper.findByScope("PLATFORM");
        Map<String, SysRole> roleMap = platformRoles.stream()
                .collect(Collectors.toMap(SysRole::getCode, r -> r));
        Set<String> wanted = new LinkedHashSet<>();
        for (String code : roleCodes == null ? List.<String>of() : roleCodes) {
            if (!roleMap.containsKey(code)) {
                throw new BusinessException("非法的平台角色: " + code);
            }
            wanted.add(code);
        }
        boolean targetIsSuperAdmin = roleMapper.countUserRole(targetUserId, ROLE_SUPER_ADMIN) > 0;
        if (targetIsSuperAdmin && !wanted.contains(ROLE_SUPER_ADMIN)
                && roleMapper.countUsersByRoleCode(ROLE_SUPER_ADMIN) <= 1) {
            throw new BusinessException("系统至少需要保留一名超级管理员");
        }
        if (operatorId.equals(targetUserId) && targetIsSuperAdmin && !wanted.contains(ROLE_SUPER_ADMIN)) {
            throw new BusinessException("不能取消自己的超级管理员角色");
        }

        String beforeRoles = roleMapper.findUserRoles(targetUserId).stream()
                .filter(r -> "PLATFORM".equals(r.getScope()))
                .map(SysRole::getCode).sorted().toList().toString();
        roleMapper.deleteUserRoles(targetUserId, "PLATFORM");
        for (String code : wanted) {
            roleMapper.insertUserRole(targetUserId, roleMap.get(code).getId(), "PLATFORM");
        }
        auditService.record("USER_ROLE_ASSIGN", "USER", targetUserId,
                "platformRoles=" + wanted, WebUtils.currentIp(),
                "platformRoles=" + beforeRoles, "platformRoles=" + wanted);
    }

    /** 超级管理员重置用户密码（不需要旧密码），记录操作日志但不记录明文密码 */
    public void resetPassword(Long operatorId, Long targetUserId, String newPassword) {
        if (newPassword == null || newPassword.length() < 6 || newPassword.length() > 32) {
            throw new BusinessException("新密码长度需为 6~32 位");
        }
        SysUser target = userMapper.findById(targetUserId);
        if (target == null) {
            throw new BusinessException("用户不存在");
        }
        if (roleMapper.countUserRole(targetUserId, ROLE_SUPER_ADMIN) > 0 && !isSuperAdmin(operatorId)) {
            throw new BusinessException(403, "只有超级管理员可以重置超级管理员账号密码");
        }
        userMapper.updatePassword(targetUserId, passwordEncoder.encode(newPassword));
        sessionTokenService.revokeUserTokens(targetUserId);
        sessionRegistryService.kickAllExcept(targetUserId, "");
        auditService.record("USER_PASSWORD_RESET", "USER", targetUserId,
                "管理员重置了用户密码", WebUtils.currentIp());
    }

    private boolean isSuperAdmin(Long userId) {
        return userId != null && roleMapper.countUserRole(userId, ROLE_SUPER_ADMIN) > 0;
    }

    private void requireSuperAdmin(Long operatorId, String message) {
        if (!isSuperAdmin(operatorId)) {
            throw new BusinessException(403, message);
        }
    }

    public void updateRolePermissions(Long operatorId, Long roleId, List<Long> permissionIds) {
        requireSuperAdmin(operatorId, "只有超级管理员可以维护角色权限");
        SysRole role = roleMapper.findById(roleId);
        if (role == null) {
            throw new BusinessException("角色不存在");
        }
        if (ROLE_SUPER_ADMIN.equals(role.getCode())) {
            throw new BusinessException("超级管理员角色默认拥有全部平台权限，不可修改");
        }
        if ("MEMBER".equals(role.getScope())) {
            throw new BusinessException("买家会员角色禁止配置后台权限");
        }
        Map<Long, String> permissionScopes = new HashMap<>();
        for (var p : roleMapper.findAllPermissions()) {
            permissionScopes.put(p.getId(), p.getScope());
        }
        Set<Long> unique = new LinkedHashSet<>();
        if (permissionIds != null) {
            for (Long pid : permissionIds) {
                if (pid == null) continue;
                String scope = permissionScopes.get(pid);
                if (scope == null) throw new BusinessException("权限项不存在：" + pid);
                if (!role.getScope().equals(scope)) {
                    throw new BusinessException("角色范围 " + role.getScope() + " 不能授予 " + scope + " 范围权限（权限ID " + pid + "）");
                }
                unique.add(pid);
            }
        }
        roleMapper.deleteRolePermissions(roleId);
        for (Long pid : unique) {
            roleMapper.insertRolePermission(roleId, pid);
        }
        auditService.record("ROLE_PERMISSION_UPDATE", "ROLE", roleId,
                "permissionIds=" + permissionIds, WebUtils.currentIp());
    }

    /** 自助找回密码：用户名 + 绑定手机号双重核验后重置 */
    @Transactional
    public void forgotPassword(String username, String phone, String newPassword) {
        if (newPassword == null || !newPassword.matches("^(?=.*[A-Za-z])(?=.*\\d).{8,32}$")) {
            throw new BusinessException("新密码需为8-32位且同时包含字母和数字");
        }
        SysUser user = userMapper.findByUsername(username == null ? "" : username.trim());
        if (user == null || phone == null || user.getPhone() == null || !user.getPhone().equals(phone.trim())) {
            throw new BusinessException("用户名与绑定手机号不匹配，无法找回");
        }
        if (!"NORMAL".equals(user.getStatus())) {
            throw new BusinessException("账号当前不可用，请联系平台客服");
        }
        userMapper.updatePassword(user.getId(), passwordEncoder.encode(newPassword));
        sessionTokenService.revokeUserTokens(user.getId());
        sessionRegistryService.kickAllExcept(user.getId(), "");
        saveLoginLog(user.getId(), user.getUsername(), WebUtils.currentIp(), WebUtils.currentUserAgent(), true, "自助重置密码");
        auditService.record("USER_PASSWORD_FORGOT", "USER", user.getId(), "用户通过绑定手机号自助重置密码", WebUtils.currentIp());
    }

    public List<SysLoginLog> loginLogsByUser(Long userId) {
        return loginLogMapper.findByUserId(userId, 20);
    }

    /** 账号注销：校验密码、余额与未完结订单，注销后不可登录 */
    @Transactional
    public void cancelAccount(Long userId, String password) {
        SysUser user = userMapper.findById(userId);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        if (password == null || !passwordEncoder.matches(password, user.getPassword())) {
            throw new BusinessException("登录密码不正确");
        }
        if (roleMapper.countUserRole(userId, ROLE_SUPER_ADMIN) > 0) {
            throw new BusinessException("超级管理员账号不能自助注销");
        }
        Integer merchantCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM merchant WHERE user_id = ?", Integer.class, userId);
        if (merchantCount != null && merchantCount > 0) {
            throw new BusinessException("当前账号已入驻商家，请先处理店铺与结算后再注销");
        }
        Integer activeOrders = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_main WHERE user_id = ? AND status NOT IN ('COMPLETED','CANCELLED','CLOSED','REFUNDED','CANCELLED_BY_TIMEOUT')",
                Integer.class, userId);
        if (activeOrders != null && activeOrders > 0) {
            throw new BusinessException("您还有未完成的订单，请处理完成后再注销");
        }
        java.math.BigDecimal balance = jdbcTemplate.queryForObject(
                "SELECT COALESCE(balance, 0) FROM user_wallet WHERE user_id = ?", java.math.BigDecimal.class, userId);
        if (balance != null && balance.compareTo(java.math.BigDecimal.ZERO) > 0) {
            throw new BusinessException("钱包仍有余额，请消费完毕后再注销");
        }
        userMapper.updateStatus(userId, "CANCELLED");
        auditService.record("USER_CANCEL_SELF", "USER", userId, "用户自助注销账号", WebUtils.currentIp());
    }

    public Map<String, Object> notificationSettings(Long userId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT order_enabled, promo_enabled, system_enabled FROM user_notification_setting WHERE user_id = ?", userId);
        Map<String, Object> m = new LinkedHashMap<>();
        if (rows.isEmpty()) {
            m.put("orderEnabled", true);
            m.put("promoEnabled", true);
            m.put("systemEnabled", true);
        } else {
            Map<String, Object> r = rows.get(0);
            m.put("orderEnabled", flagValue(r.get("order_enabled")));
            m.put("promoEnabled", flagValue(r.get("promo_enabled")));
            m.put("systemEnabled", flagValue(r.get("system_enabled")));
        }
        return m;
    }

    public void saveNotificationSettings(Long userId, Map<String, Object> body) {
        boolean order = toBool(body == null ? null : body.get("orderEnabled"), true);
        boolean promo = toBool(body == null ? null : body.get("promoEnabled"), true);
        boolean system = toBool(body == null ? null : body.get("systemEnabled"), true);
        jdbcTemplate.update("""
                INSERT INTO user_notification_setting(user_id, order_enabled, promo_enabled, system_enabled)
                VALUES(?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE order_enabled = VALUES(order_enabled),
                    promo_enabled = VALUES(promo_enabled), system_enabled = VALUES(system_enabled)
                """, userId, order ? 1 : 0, promo ? 1 : 0, system ? 1 : 0);
    }

    private boolean flagValue(Object v) {
        if (v == null) return true;
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() == 1;
        String s = String.valueOf(v);
        return "1".equals(s) || "true".equalsIgnoreCase(s);
    }

    private boolean toBool(Object v, boolean def) {
        if (v == null) return def;
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() == 1;
        String s = String.valueOf(v);
        if ("true".equalsIgnoreCase(s) || "1".equals(s)) return true;
        if ("false".equalsIgnoreCase(s) || "0".equals(s)) return false;
        return def;
    }

    public void applyInvoice(Long userId, Long orderId, Map<String, Object> body) {
        String title = body == null || body.get("title") == null ? "" : body.get("title").toString().trim();
        String email = body == null || body.get("email") == null ? "" : body.get("email").toString().trim();
        String taxNo = body == null || body.get("taxNo") == null ? "" : body.get("taxNo").toString().trim();
        if (title.isEmpty()) throw new BusinessException("请填写发票抬头");
        if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new BusinessException("请填写正确的接收邮箱");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, user_id, status FROM order_main WHERE id = ?", orderId);
        if (rows.isEmpty() || !userId.equals(((Number) rows.get(0).get("user_id")).longValue())) {
            throw new BusinessException("订单不存在");
        }
        String status = String.valueOf(rows.get(0).get("status"));
        Long shippedSubs = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM order_sub WHERE order_id = ? AND status IN ('SHIPPED','COMPLETED')
                """, Long.class, orderId);
        if (!List.of("SHIPPED", "COMPLETED").contains(status)
                && (shippedSubs == null || shippedSubs == 0)) {
            throw new BusinessException("订单发货后才能申请开具发票");
        }
        jdbcTemplate.update("""
                UPDATE order_main SET invoice_title = ?, invoice_tax_no = ?, invoice_email = ?, invoice_applied_at = NOW()
                WHERE id = ? AND user_id = ?
                """, title, taxNo.isEmpty() ? null : taxNo, email, orderId, userId);
        invoiceService.generateForOrderId(orderId);
        auditService.record("ORDER_INVOICE_APPLY", "ORDER", orderId, "title=" + title, WebUtils.currentIp());
    }

    public List<SysLoginLog> recentLoginLogs() {
        return loginLogMapper.findRecent();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) return "";
        String p = phone.trim();
        if (p.length() <= 4) return "****";
        if (p.length() <= 7) return p.substring(0, 2) + "****";
        return p.substring(0, 3) + "****" + p.substring(p.length() - 4);
    }

    private String maskEmail(String email) {
        if (email == null || email.isBlank()) return "";
        String e = email.trim();
        int at = e.indexOf('@');
        if (at <= 0) return "****";
        String name = e.substring(0, at);
        String domain = e.substring(at);
        if (name.length() <= 2) return name.charAt(0) + "***" + domain;
        return name.substring(0, 2) + "***" + domain;
    }
}