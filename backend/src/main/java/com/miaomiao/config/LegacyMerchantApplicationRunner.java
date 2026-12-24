package com.miaomiao.config;

import com.miaomiao.merchant.service.MerchantService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 上线迁移：历史待审入驻申请按现行自动预审口径一次性处理。
 * 资质缺失的申请已被 PlatformUpgradeInitializer 自动驳回，这里只处理资料完整的。
 */
@Slf4j
@Component
@Order(3)
@RequiredArgsConstructor
public class LegacyMerchantApplicationRunner implements ApplicationRunner {

    private final MerchantService merchantService;

    @Override
    public void run(ApplicationArguments args) {
        int converted = merchantService.autoApprovePendingApplications();
        log.info("存量入驻申请自动审核完成：{} 条转为已通过并自动开店", converted);
    }
}
