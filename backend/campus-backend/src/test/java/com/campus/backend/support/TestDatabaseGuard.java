package com.campus.backend.support;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 资金测试数据库防误连守卫。
 *
 * <p>资金相关测试在访问任何业务表之前，必须先确认实际连接的数据库
 * 是独立测试库 {@value #REQUIRED_DATABASE}；否则立即抛出异常终止测试，
 * 不允许回退到开发库继续执行。</p>
 */
public final class TestDatabaseGuard {

    /** 资金测试唯一允许连接的数据库名称 */
    public static final String REQUIRED_DATABASE = "campus_second_hand_test";

    private TestDatabaseGuard() {
    }

    /**
     * 校验当前数据源实际连接的数据库名称。
     * 必须在执行任何业务 SQL 之前调用。
     *
     * @param dataSource 当前测试使用的数据源
     * @throws IllegalStateException 数据源为空、无法连接或数据库名称不是测试库
     */
    public static void verify(DataSource dataSource) {

        if (dataSource == null) {
            throw new IllegalStateException(
                    "资金测试拒绝执行：未获取到 DataSource，无法校验数据库名称");
        }

        String currentDatabase;

        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT DATABASE()")) {

            if (!resultSet.next()) {
                throw new IllegalStateException(
                        "资金测试拒绝执行：无法读取当前数据库名称");
            }

            currentDatabase = resultSet.getString(1);

        } catch (SQLException e) {
            throw new IllegalStateException(
                    "资金测试拒绝执行：数据库连接校验失败", e);
        }

        if (!REQUIRED_DATABASE.equals(currentDatabase)) {
            throw new IllegalStateException(
                    "资金测试拒绝执行：当前数据库为 [" + currentDatabase + "]，"
                            + "要求必须是 [" + REQUIRED_DATABASE + "]。"
                            + "请使用 test Profile 运行资金测试。");
        }
    }
}
