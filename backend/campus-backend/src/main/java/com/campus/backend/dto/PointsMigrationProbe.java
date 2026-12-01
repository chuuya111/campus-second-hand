
package com.campus.backend.dto;

import lombok.Data;

/**
 * 积分迁移完整性探测结果（只读 information_schema 的计数快照）。
 *
 * <p>每个字段表示“已存在的必要对象数量”，由 {@code PlatformAccountMapper.probePointsMigration()}
 * 一次性返回，用于区分 LEGACY / READY / PARTIAL_OR_INVALID 三态。</p>
 */
@Data
public class PointsMigrationProbe {

    /** platform_account 必需新增列数量，期望 7 */
    private Integer platformAccountColumns;

    /** orders 必需新增列数量，期望 3 */
    private Integer ordersColumns;

    /** merchant_order 必需新增列数量，期望 3 */
    private Integer merchantOrderColumns;

    /** order_item 必需新增列数量，期望 8 */
    private Integer orderItemColumns;

    /** settlement_record 必需新增列数量，期望 2 */
    private Integer settlementRecordColumns;

    /** 必需新增表数量，期望 2（points_account、points_subsidy_record；不含旧版 points_record） */
    private Integer pointsTables;

    /** points_account 必要字段数量，期望 5 */
    private Integer accountColumns;

    /** points_record 本阶段新增必要字段数量，期望 6 */
    private Integer recordColumns;

    /** points_subsidy_record 必要字段数量，期望 18 */
    private Integer subsidyColumns;

    /** uk_points_account_user 是否精确定义（points_account.user_id 唯一），正确为 1 */
    private Integer accountUserIndex;

    /** uk_points_business_no 是否精确定义（points_record.business_no 唯一），正确为 1 */
    private Integer recordBusinessNoIndex;

    /** uk_subsidy_order_item 是否精确定义（points_subsidy_record.order_item_id 唯一），正确为 1 */
    private Integer subsidyOrderItemIndex;

    /** 旧支付依赖表数量，期望 7 */
    private Integer legacyTables;

    /** 旧支付依赖列数量，期望 12（含 points_record 旧字段） */
    private Integer legacyColumns;
}
