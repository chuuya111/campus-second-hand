
package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.entity.PlatformAccount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;

@Mapper
public interface PlatformAccountMapper extends BaseMapper<PlatformAccount> {

    /**
     * 锁定平台账户行，用于记录入账前后余额
     */
    @Select("SELECT * FROM platform_account WHERE id = #{id} FOR UPDATE")
    PlatformAccount selectByIdForUpdate(@Param("id") Long id);

    /**
     * 显式读取全部平台账户字段（含托管现金、准备金与迁移基线）。
     * BaseMapper 的 selectById 不选择迁移新增列，避免迁移批准前报错。
     */
    @Select("SELECT * FROM platform_account WHERE id = #{id}")
    PlatformAccount selectByIdIncludingReserve(@Param("id") Long id);

    /**
     * 一次性探测积分迁移完整性（只读 information_schema，不执行任何 DDL/DML）。
     *
     * <p>同时统计新增结构（列/表/唯一索引）与旧支付依赖结构，供上层做三态判断：
     * LEGACY（新增结构为 0 且旧结构完整）、READY（新增结构全部齐全）、
     * PARTIAL_OR_INVALID（其余情况）。</p>
     */
    @Select("SELECT "
            + "(SELECT COUNT(*) FROM information_schema.COLUMNS "
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'platform_account' "
            + " AND COLUMN_NAME IN ('held_amount','reserved_amount','opening_balance',"
            + "'opening_held_amount','opening_reserved_amount','opening_at','opening_flow_id')) "
            + " AS platformAccountColumns, "
            + "(SELECT COUNT(*) FROM information_schema.COLUMNS "
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' "
            + " AND COLUMN_NAME IN ('points_used','points_discount_amount','cash_pay_amount')) "
            + " AS ordersColumns, "
            + "(SELECT COUNT(*) FROM information_schema.COLUMNS "
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'merchant_order' "
            + " AND COLUMN_NAME IN ('points_discount_amount','cash_pay_amount','points_eligible_at')) "
            + " AS merchantOrderColumns, "
            + "(SELECT COUNT(*) FROM information_schema.COLUMNS "
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_item' "
            + " AND COLUMN_NAME IN ('points_discount_amount','cash_pay_amount','points_used',"
            + "'points_grant_status','points_granted','points_clawed_back',"
            + "'points_granted_at','points_clawed_back_at')) "
            + " AS orderItemColumns, "
            + "(SELECT COUNT(*) FROM information_schema.COLUMNS "
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_record' "
            + " AND COLUMN_NAME IN ('points_discount_amount','cash_pay_amount')) "
            + " AS settlementRecordColumns, "
            + "(SELECT COUNT(DISTINCT TABLE_NAME) FROM information_schema.TABLES "
            + " WHERE TABLE_SCHEMA = DATABASE() "
            + " AND TABLE_NAME IN ('points_account','points_subsidy_record')) "
            + " AS pointsTables, "
            + "(SELECT COUNT(*) FROM information_schema.COLUMNS "
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'points_account' "
            + " AND COLUMN_NAME IN ('id','user_id','balance','created_at','updated_at')) "
            + " AS accountColumns, "
            + "(SELECT COUNT(*) FROM information_schema.COLUMNS "
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'points_record' "
            + " AND COLUMN_NAME IN ('business_no','order_id','order_item_id',"
            + "'balance_before','balance_after','grant_source')) "
            + " AS recordColumns, "
            + "(SELECT COUNT(*) FROM information_schema.COLUMNS "
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'points_subsidy_record' "
            + " AND COLUMN_NAME IN ('id','order_id','merchant_order_id','order_item_id',"
            + "'settlement_record_id','merchant_id','points_used','subsidy_amount','status',"
            + "'reserve_amount','reserve_status','reserved_at','released_at',"
            + "'release_settlement_id','settled_at','reversed_at','return_request_id','created_at')) "
            + " AS subsidyColumns, "
            + "(SELECT COUNT(*) FROM ("
            + " SELECT 1 FROM information_schema.STATISTICS"
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'points_account'"
            + " AND INDEX_NAME = 'uk_points_account_user' AND NON_UNIQUE = 0"
            + " GROUP BY INDEX_NAME"
            + " HAVING LOWER(GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX)) = 'user_id'"
            + ") account_uk) "
            + " AS accountUserIndex, "
            + "(SELECT COUNT(*) FROM ("
            + " SELECT 1 FROM information_schema.STATISTICS"
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'points_record'"
            + " AND INDEX_NAME = 'uk_points_business_no' AND NON_UNIQUE = 0"
            + " GROUP BY INDEX_NAME"
            + " HAVING LOWER(GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX)) = 'business_no'"
            + ") record_uk) "
            + " AS recordBusinessNoIndex, "
            + "(SELECT COUNT(*) FROM ("
            + " SELECT 1 FROM information_schema.STATISTICS"
            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'points_subsidy_record'"
            + " AND INDEX_NAME = 'uk_subsidy_order_item' AND NON_UNIQUE = 0"
            + " GROUP BY INDEX_NAME"
            + " HAVING LOWER(GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX)) = 'order_item_id'"
            + ") subsidy_uk) "
            + " AS subsidyOrderItemIndex, "
            + "(SELECT COUNT(DISTINCT TABLE_NAME) FROM information_schema.TABLES "
            + " WHERE TABLE_SCHEMA = DATABASE() "
            + " AND TABLE_NAME IN ('orders','merchant_order','order_item','platform_account',"
            + "'wallet','wallet_record','platform_flow')) "
            + " AS legacyTables, "
            + "(SELECT COUNT(*) FROM information_schema.COLUMNS "
            + " WHERE TABLE_SCHEMA = DATABASE() AND ("
            + " (TABLE_NAME = 'platform_account' AND COLUMN_NAME = 'balance') "
            + " OR (TABLE_NAME = 'orders' AND COLUMN_NAME IN ('status','paid_at','user_id')) "
            + " OR (TABLE_NAME = 'merchant_order' AND COLUMN_NAME = 'status') "
            + " OR (TABLE_NAME = 'order_item' AND COLUMN_NAME = 'amount') "
            + " OR (TABLE_NAME = 'wallet' AND COLUMN_NAME = 'balance') "
            + " OR (TABLE_NAME = 'points_record' AND COLUMN_NAME IN "
            + "     ('user_id','points','record_type','description','created_at')))) "
            + " AS legacyColumns")
    com.campus.backend.dto.PointsMigrationProbe probePointsMigration();

    /**
     * 结算出账并释放托管（仅迁移完整时使用）。
     *
     * <p>一次原子更新完成两件事：现金余额扣减商家应得 {@code sellerAmount}、
     * 托管现金释放 {@code cashPayAmount}。任一不足则整体失败，调用方必须回滚。</p>
     *
     * <p><b>本方法不修改 {@code reserved_amount}</b>：积分准备金只能由
     * {@code PlatformReserveService.releasePointsSubsidy} 按明细扣减一次，
     * 避免同一笔准备金被重复扣减。</p>
     *
     * <p>本方法不写现金流水；现金流水由结算流程按 {@code -S_i} 逐笔记录。</p>
     */
    @Update("UPDATE platform_account "
            + "SET balance = balance - #{sellerAmount}, "
            + "    held_amount = held_amount - #{cashPayAmount}, "
            + "    updated_at = NOW() "
            + "WHERE id = #{id} "
            + "  AND balance >= #{sellerAmount} "
            + "  AND held_amount >= #{cashPayAmount}")
    int settleRelease(
            @Param("id") Long id,
            @Param("sellerAmount") BigDecimal sellerAmount,
            @Param("cashPayAmount") BigDecimal cashPayAmount
    );

    /**
     * 支付收款：平台现金余额与买家托管现金同时增加，各增加一次。
     *
     * <p>只修改 {@code balance} 与 {@code held_amount}，不修改 {@code reserved_amount}。
     * 积分抵扣的准备金由 {@code PlatformReserveService} 单独预留，不得在本方法内处理；
     * 调用方必须写一条金额为本次实际现金支付的 {@code platform_flow}。</p>
     */
    @Update("UPDATE platform_account "
            + "SET balance = balance + #{cashPayAmount}, "
            + "    held_amount = held_amount + #{cashPayAmount}, "
            + "    updated_at = NOW() "
            + "WHERE id = #{id}")
    int receivePayment(
            @Param("id") Long id,
            @Param("cashPayAmount") BigDecimal cashPayAmount
    );

    /**
     * 平台账户增加现金余额。
     *
     * <p>只修改 {@code balance}，由既有支付流程使用；调用方必须同时写
     * {@code platform_flow} 现金流水。</p>
     */
    @Update("UPDATE platform_account SET balance = balance + #{amount} WHERE id = #{id}")
    int addBalance(
            @Param("id") Long id,
            @Param("amount") BigDecimal amount
    );

    /**
     * 条件扣减平台现金余额。
     *
     * <p>只修改 {@code balance}，由既有结算/退款流程使用；影响行数为 0
     * 表示账户不存在或余额不足，调用方必须回滚并写现金流水。</p>
     */
    @Update("UPDATE platform_account SET balance = balance - #{amount} "
            + "WHERE id = #{id} AND balance >= #{amount}")
    int deductBalance(
            @Param("id") Long id,
            @Param("amount") BigDecimal amount
    );

    /**
     * 积分补贴准备金原子预留。
     *
     * <p><b>只修改 {@code reserved_amount}</b>，不修改 {@code balance}、不修改
     * {@code held_amount}。平台现金入账与托管增加属于支付流程职责，由支付流程
     * 自己写现金流水，禁止在本方法或 {@link com.campus.backend.service.PlatformReserveService}
     * 中重复记账。</p>
     *
     * <p>WHERE 使用更新前的 {@code balance/held_amount/reserved_amount} 判断可用金额：
     * 可用金额 = balance - held_amount - reserved_amount，必须足以覆盖本次预留，
     * 否则返回 0，由调用方抛异常回滚。条件只读现金字段，不写入现金字段。</p>
     *
     * <p>影响行数为 0 表示账户不存在或可用金额不足。</p>
     */
    @Update("UPDATE platform_account "
            + "SET reserved_amount = reserved_amount + #{discount}, "
            + "    updated_at = NOW() "
            + "WHERE id = #{id} "
            + "  AND balance - held_amount - reserved_amount >= #{discount}")
    int reservePointsSubsidy(
            @Param("id") Long id,
            @Param("discount") BigDecimal discount
    );

    /**
     * 结算时原子释放积分补贴准备金。
     *
     * <p><b>只减少 {@code reserved_amount}</b>，不修改 {@code balance}、不修改
     * {@code held_amount}。商家结算现金扣减与托管释放属于结算流程职责，由结算
     * 流程自己写现金流水，禁止在这里重复扣现金。</p>
     *
     * <p>影响行数为 0 表示账户不存在或准备金不足，调用方必须回滚整个事务。</p>
     */
    @Update("UPDATE platform_account "
            + "SET reserved_amount = reserved_amount - #{discount}, "
            + "    updated_at = NOW() "
            + "WHERE id = #{id} "
            + "  AND reserved_amount >= #{discount}")
    int releasePointsSubsidy(
            @Param("id") Long id,
            @Param("discount") BigDecimal discount
    );
}
