package com.campus.backend;

import com.campus.backend.dto.PointsMigrationProbe;
import com.campus.backend.service.OrderService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 积分迁移三态判定单元测试（纯逻辑，不连接数据库）。
 *
 * <p>覆盖：新旧结构完整性、两张新增积分表必要字段完整性、唯一索引的精确定义
 * （所属表/列/唯一性）以及探测结果缺失。真实 information_schema 不在本测试范围。</p>
 */
class PointsMigrationStateTest {

    @Test
    void shouldClassifyReadyWhenAllStructuresAndColumnsAreComplete() {

        assertEquals(OrderService.MigrationState.READY,
                OrderService.classify(readyProbe()));
    }

    @Test
    void shouldClassifyCompleteLegacyStructureAsLegacy() {

        assertEquals(OrderService.MigrationState.LEGACY,
                OrderService.classify(probe(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 7, 12)));
    }

    @Test
    void shouldClassifyMissingPointsAccountColumnAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(4, 6, 18, 7, 3, 3, 8, 2, 2, 1, 1, 1, 7, 12)));
    }

    @Test
    void shouldClassifyMissingPointsRecordColumnAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(5, 5, 18, 7, 3, 3, 8, 2, 2, 1, 1, 1, 7, 12)));
    }

    @Test
    void shouldClassifyMissingSubsidyColumnAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(5, 6, 17, 7, 3, 3, 8, 2, 2, 1, 1, 1, 7, 12)));
    }

    @Test
    void shouldClassifyReadyNewStructureWithMissingLegacyTableAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(5, 6, 18, 7, 3, 3, 8, 2, 2, 1, 1, 1, 6, 12)));
    }

    @Test
    void shouldClassifyReadyNewStructureWithMissingLegacyColumnAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(5, 6, 18, 7, 3, 3, 8, 2, 2, 1, 1, 1, 7, 11)));
    }

    @Test
    void shouldClassifyHeldColumnOnlyAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 7, 12)));
    }

    @Test
    void shouldClassifyMissingCoreTableAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(5, 6, 18, 7, 3, 3, 8, 2, 1, 1, 1, 1, 7, 12)));
    }

    @Test
    void shouldClassifyIndexOnWrongTableAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(5, 6, 18, 7, 3, 3, 8, 2, 2, 0, 1, 1, 7, 12)));
    }

    @Test
    void shouldClassifyIndexWithWrongColumnsAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(5, 6, 18, 7, 3, 3, 8, 2, 2, 1, 0, 1, 7, 12)));
    }

    @Test
    void shouldClassifyNonUniqueIndexAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(5, 6, 18, 7, 3, 3, 8, 2, 2, 1, 1, 0, 7, 12)));
    }

    @Test
    void shouldClassifyNullProbeAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(null));
    }

    @Test
    void shouldClassifyNullCountsAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(new PointsMigrationProbe()));
    }

    @Test
    void shouldClassifyOldPointsRecordOnlyAsLegacy() {

        // pointsTables 只统计 points_account / points_subsidy_record；
        // 旧版 points_record 不参与新增表计数，因此旧库应为 0。
        assertEquals(OrderService.MigrationState.LEGACY,
                OrderService.classify(probe(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 7, 12)));
    }

    @Test
    void shouldClassifyOnlyOneNewPointsTableAsPartial() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 7, 12)));
    }

    @Test
    void shouldNotClassifyReadyWhenOnlyOneNewPointsTableExists() {

        assertEquals(OrderService.MigrationState.PARTIAL_OR_INVALID,
                OrderService.classify(probe(5, 6, 18, 7, 3, 3, 8, 2, 1, 1, 1, 1, 7, 12)));
    }

    private static PointsMigrationProbe readyProbe() {
        return probe(5, 6, 18, 7, 3, 3, 8, 2, 2, 1, 1, 1, 7, 12);
    }

    private static PointsMigrationProbe probe(
            int accountColumns,
            int recordColumns,
            int subsidyColumns,
            int platformAccountColumns,
            int ordersColumns,
            int merchantOrderColumns,
            int orderItemColumns,
            int settlementRecordColumns,
            int pointsTables,
            int accountUserIndex,
            int recordBusinessNoIndex,
            int subsidyOrderItemIndex,
            int legacyTables,
            int legacyColumns) {

        PointsMigrationProbe probe = new PointsMigrationProbe();
        probe.setAccountColumns(accountColumns);
        probe.setRecordColumns(recordColumns);
        probe.setSubsidyColumns(subsidyColumns);
        probe.setPlatformAccountColumns(platformAccountColumns);
        probe.setOrdersColumns(ordersColumns);
        probe.setMerchantOrderColumns(merchantOrderColumns);
        probe.setOrderItemColumns(orderItemColumns);
        probe.setSettlementRecordColumns(settlementRecordColumns);
        probe.setPointsTables(pointsTables);
        probe.setAccountUserIndex(accountUserIndex);
        probe.setRecordBusinessNoIndex(recordBusinessNoIndex);
        probe.setSubsidyOrderItemIndex(subsidyOrderItemIndex);
        probe.setLegacyTables(legacyTables);
        probe.setLegacyColumns(legacyColumns);

        return probe;
    }
}
