package com.miaomiao;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 校验无论宿主机时区如何，JVM 与数据库会话都统一使用北京时间（UTC+8）。 */
@SpringBootTest
class TimeZoneConfigTest {

    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void jvmAndDbSessionUseChinaTimeZone() {
        assertEquals("Asia/Shanghai", TimeZone.getDefault().getID());
        assertEquals(ZoneOffset.ofHours(8), java.time.OffsetDateTime.now().getOffset());

        String dbTz = jdbcTemplate.queryForObject("SELECT @@session.time_zone", String.class);
        assertEquals("+08:00", dbTz, "数据库会话时区应为 +08:00");

        LocalDateTime dbNow = jdbcTemplate.queryForObject("SELECT NOW()", LocalDateTime.class);
        long diffSeconds = Math.abs(Duration.between(LocalDateTime.now(BEIJING), dbNow).getSeconds());
        assertTrue(diffSeconds < 5, "数据库 NOW() 与北京时间偏差应在 5 秒内，实际 " + diffSeconds + " 秒");
    }
}