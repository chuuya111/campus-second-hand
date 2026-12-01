package com.campus.backend.support;

import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * 在 Spring 测试上下文启动阶段校验数据库名称。
 *
 * <p>该配置类由资金测试通过 {@code @Import} 引入。构造器在上下文刷新期间
 * 执行，早于任何测试方法和业务 SQL，因此一旦连错库会直接阻止测试启动。</p>
 */
@Configuration(proxyBeanMethods = false)
public class TestDatabaseGuardConfig {

    public TestDatabaseGuardConfig(DataSource dataSource) {
        TestDatabaseGuard.verify(dataSource);
    }
}
