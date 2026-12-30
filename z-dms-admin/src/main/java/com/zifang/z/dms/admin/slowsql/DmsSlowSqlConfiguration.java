package com.zifang.z.dms.admin.slowsql;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/** 慢 SQL 审计装配。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DmsSlowSqlProperties.class)
public class DmsSlowSqlConfiguration {

    @Bean
    public JdbcSlowSqlStore dmsSlowSqlStore(@Qualifier("dmsMetaDataSource") ObjectProvider<DataSource> metaDataSource,
                                            DmsSlowSqlProperties props) {
        DataSource ds = metaDataSource.getIfAvailable();
        if (ds == null) {
            throw new IllegalStateException(
                    "z-dms-admin 拒绝启动：慢 SQL 审计需要元数据库（表 z_dms_slow_sql），"
                            + "但上下文里没有 dmsMetaDataSource — 请把 z.dms.store-enabled 设为 true。");
        }
        return new JdbcSlowSqlStore(ds, Math.max(1, props.getRetention()));
    }

    @Bean
    public SlowSqlService dmsSlowSqlService(DmsSlowSqlProperties props, JdbcSlowSqlStore store) {
        return new SlowSqlService(props, store);
    }
}
