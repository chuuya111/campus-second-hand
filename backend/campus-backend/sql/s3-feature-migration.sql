-- ============================================================
-- 第三轮必选功能补齐：增量结构迁移（可重复执行）
-- 范围：仅新增可空列，不修改、不删除任何已有列与数据
-- 数据库：campus_second_hand / campus_second_hand_test
-- 执行方式：mysql --default-character-set=utf8mb4 <库名> -e "SOURCE <本文件绝对路径>"
-- 回滚：见文件末尾注释（仅在确认需要撤销时手工执行）
-- ============================================================

DROP PROCEDURE IF EXISTS s3_add_column;
DROP PROCEDURE IF EXISTS s3_add_index;

DELIMITER $$

CREATE PROCEDURE s3_add_column(
    IN p_table VARCHAR(64),
    IN p_column VARCHAR(64),
    IN p_definition VARCHAR(500)
)
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = p_table
          AND column_name = p_column
    ) THEN
        SET @ddl = CONCAT(
            'ALTER TABLE `', p_table, '` ADD COLUMN ',
            p_definition
        );
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

DELIMITER ;

-- 用户个人资料字段（老师要求：城市、性别、银行账号）
CALL s3_add_column(
    'sys_user', 'city',
    '`city` VARCHAR(50) DEFAULT NULL COMMENT ''所在城市'''
);
CALL s3_add_column(
    'sys_user', 'gender',
    '`gender` VARCHAR(10) DEFAULT NULL COMMENT ''性别：男/女/保密'''
);
CALL s3_add_column(
    'sys_user', 'bank_account',
    '`bank_account` CHAR(16) DEFAULT NULL COMMENT ''银行账号（16位）'''
);

-- 商家申请资料字段（老师要求：姓名、性别、手机号、银行账号）
CALL s3_add_column(
    'merchant', 'real_name',
    '`real_name` VARCHAR(50) DEFAULT NULL COMMENT ''申请人姓名'''
);
CALL s3_add_column(
    'merchant', 'gender',
    '`gender` VARCHAR(10) DEFAULT NULL COMMENT ''性别：男/女'''
);
CALL s3_add_column(
    'merchant', 'phone',
    '`phone` VARCHAR(20) DEFAULT NULL COMMENT ''联系电话'''
);
CALL s3_add_column(
    'merchant', 'bank_account',
    '`bank_account` CHAR(16) DEFAULT NULL COMMENT ''结算银行账号（16位）'''
);

DROP PROCEDURE IF EXISTS s3_add_column;
DROP PROCEDURE IF EXISTS s3_add_index;

-- ------------------------------------------------------------
-- 回滚（仅在明确需要撤销本迁移时执行；会丢失这些新增列中的数据）
-- ALTER TABLE sys_user
--     DROP COLUMN city,
--     DROP COLUMN gender,
--     DROP COLUMN bank_account;
-- ALTER TABLE merchant
--     DROP COLUMN real_name,
--     DROP COLUMN gender,
--     DROP COLUMN phone,
--     DROP COLUMN bank_account;
-- ------------------------------------------------------------
