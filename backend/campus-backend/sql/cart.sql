-- ============================================================
-- 购物车模块数据库脚本
-- 数据库：campus_second_hand
-- 说明：当前数据库中已存在 cart 表，本脚本仅做结构说明与幂等创建，
--       使用 CREATE TABLE IF NOT EXISTS，不会删除或重建已有表和数据。
-- ============================================================

CREATE TABLE IF NOT EXISTS `cart` (
    -- 购物车明细主键，自增
    `id`          BIGINT   NOT NULL AUTO_INCREMENT COMMENT '购物车明细ID',
    -- 购物车归属用户，对应 sys_user.id（从 JWT 中解析，不接受前端传入）
    `user_id`     BIGINT   NOT NULL                COMMENT '用户ID，关联 sys_user.id',
    -- 商品ID，对应 product.id
    `product_id`  BIGINT   NOT NULL                COMMENT '商品ID，关联 product.id',
    -- 购买数量，必须大于 0，且不能超过商品当前库存
    `quantity`    INT      NOT NULL DEFAULT 1      COMMENT '购买数量',
    -- 是否勾选：1 已勾选，0 未勾选
    `selected`    TINYINT  NOT NULL DEFAULT 1      COMMENT '是否勾选：1已勾选，0未勾选',
    -- 加入购物车时间
    `created_at`  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',

    PRIMARY KEY (`id`),

    -- 同一用户同一商品只允许一条记录，重复添加时合并数量
    UNIQUE KEY `uk_cart_user_product` (`user_id`, `product_id`),

    KEY `fk_cart_product` (`product_id`),

    CONSTRAINT `fk_cart_product` FOREIGN KEY (`product_id`) REFERENCES `product` (`id`),
    CONSTRAINT `fk_cart_user` FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='购物车明细表';
