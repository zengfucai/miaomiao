package com.miaomiao.config;

import com.miaomiao.user.entity.SysUser;
import com.miaomiao.user.mapper.UserMapper;
import com.miaomiao.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 启动初始化：确保超级管理员账号存在（不存在才创建，不覆盖已有密码）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {

    private final UserMapper userMapper;
    private final UserService userService;
    private final BCryptPasswordEncoder passwordEncoder;

    @Value("${miaomiao.init.admin-username:admin}")
    private String adminUsername;

    @Value("${miaomiao.init.admin-password:Admin@123456}")
    private String adminPassword;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        SysUser existing = userMapper.findByUsername(adminUsername);
        if (existing == null) {
            SysUser admin = new SysUser();
            admin.setUsername(adminUsername);
            admin.setPassword(passwordEncoder.encode(adminPassword));
            admin.setNickname("超级管理员");
            admin.setStatus("NORMAL");
            userMapper.insert(admin);
            userService.grantRole(admin.getId(), UserService.ROLE_SUPER_ADMIN, "PLATFORM");
            log.info("已初始化超级管理员账号 [{}]，请首次登录后尽快修改密码", adminUsername);
        } else if (userService.hasRole(existing.getId(), UserService.ROLE_SUPER_ADMIN)
                && userMapper.findById(existing.getId()).getStatus().equals("NORMAL")) {
            log.info("超级管理员账号 [{}] 已存在", adminUsername);
        }
    }
}