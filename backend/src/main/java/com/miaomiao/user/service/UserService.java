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
    private final JdbcTemplate jdbcTemplate;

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
        if (ROLE_MERCHANT.equals(roleType)) {
            grantRole(user.getId(), ROLE_MERCHANT, "MEMBER");
        }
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
            saveLoginLog(user.getId(), username, ip, ua, false, "账号已被禁用");
            throw new BusinessException("账号已被禁用，请联系平台");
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
        String nickname = req.getNickname() == null || req.getNickname().isBlank()
                ? user.getNickname() : req.getNickname().trim();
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
            item.put("phone", u.getPhone());
            item.put("email", u.getEmail());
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
                "status=" + status, WebUtils.currentIp());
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

        roleMapper.deleteUserRoles(targetUserId, "PLATFORM");
        for (String code : wanted) {
            roleMapper.insertUserRole(targetUserId, roleMap.get(code).getId(), "PLATFORM");
        }
        auditService.record("USER_ROLE_ASSIGN", "USER", targetUserId,
                "platformRoles=" + wanted, WebUtils.currentIp());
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
        roleMapper.deleteRolePermissions(roleId);
        if (permissionIds != null) {
            for (Long pid : permissionIds) {
                roleMapper.insertRolePermission(roleId, pid);
            }
        }
        auditService.record("ROLE_PERMISSION_UPDATE", "ROLE", roleId,
                "permissionIds=" + permissionIds, WebUtils.currentIp());
    }

    public List<SysLoginLog> recentLoginLogs() {
        return loginLogMapper.findRecent();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}