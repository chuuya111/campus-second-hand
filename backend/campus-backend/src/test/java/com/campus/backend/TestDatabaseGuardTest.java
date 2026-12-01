package com.campus.backend;

import com.campus.backend.support.TestDatabaseGuard;
import com.campus.backend.support.TestDatabaseGuardConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 防误连守卫验证：只验证数据库名称断言本身，不调用任何资金业务接口。
 *
 * <p>验证点：</p>
 * <ol>
 *     <li>test Profile 下 Spring 数据源实际连接的数据库是 campus_second_hand_test。</li>
 *     <li>连接非测试库时守卫会立即抛出异常，阻止测试继续执行。</li>
 * </ol>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class TestDatabaseGuardTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void springDataSourceConnectsToTestDatabase() throws Exception {

        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT DATABASE()")) {

            assertTrue(resultSet.next(), "必须能读取当前数据库名称");
            assertEquals(TestDatabaseGuard.REQUIRED_DATABASE,
                    resultSet.getString(1));
        }
    }

    @Test
    void guardRejectsNonTestDatabase() {

        DriverManagerDataSource foreign = new DriverManagerDataSource();
        foreign.setDriverClassName("com.mysql.cj.jdbc.Driver");
        foreign.setUrl("jdbc:mysql://localhost:3306/information_schema"
                + "?useSSL=false&allowPublicKeyRetrieval=true"
                + "&serverTimezone=Asia/Shanghai");
        foreign.setUsername(System.getenv().getOrDefault("DB_USERNAME", "root"));
        foreign.setPassword(System.getenv().getOrDefault("DB_PASSWORD", ""));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> TestDatabaseGuard.verify(foreign));

        assertTrue(exception.getMessage().contains("资金测试拒绝执行"),
                "守卫必须给出明确的拒绝原因");
    }
}
