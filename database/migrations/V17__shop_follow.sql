-- 店铺关注：一个用户对一家店铺只能关注一次
CREATE TABLE IF NOT EXISTS user_shop_follow (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    shop_id BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_user_shop_follow (user_id, shop_id),
    KEY idx_shop_follow_shop (shop_id, created_at),
    KEY idx_shop_follow_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
