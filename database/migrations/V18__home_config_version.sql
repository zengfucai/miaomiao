-- 首页装修版本历史：每次保存/回滚生成一个不可变快照
CREATE TABLE IF NOT EXISTS home_config_version (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    version_no INT NOT NULL,
    snapshot_json TEXT NOT NULL,
    change_summary VARCHAR(255) NULL,
    created_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_home_config_version_no (version_no),
    KEY idx_home_config_version_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
