package com.zifang.z.dms.admin.workorder;

import com.zifang.z.dms.admin.audit.AuditTrailService;
import com.zifang.z.dms.admin.slowsql.SlowSqlService;
import com.zifang.z.dms.core.explorer.SqlExecutor;
import com.zifang.z.dms.core.explorer.SqlStatementGuard;
import com.zifang.z.wf.core.config.WfProperties;
import com.zifang.z.wf.core.persistence.JdbcWorkflowPersistence;
import com.zifang.z.wf.core.persistence.WfPersistence;
import com.zifang.z.wf.core.service.WfRepositoryService;
import com.zifang.z.wf.core.service.WfRuntimeService;
import com.zifang.z.wf.core.service.WfTaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * SQL 审批工单装配：把 z-wf 持久化显式钉到元数据库 {@code dmsMetaDataSource} 上。
 *
 * <p>⚠️ 必须覆盖 {@code wfPersistence}：z-wf 自动装配默认用 {@code ObjectProvider<DataSource>.getIfAvailable()}，
 * 容器里一旦出现多个 DataSource 会选错或炸；这里以 {@code @Qualifier} 明确取唯一元数据库，
 * 且不注册第二个 DataSource bean（starter 的 {@code dmsDataSourceDefStore} 按类型注入）。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DmsWorkorderProperties.class)
public class DmsWorkorderConfiguration {

    private static final Logger log = LoggerFactory.getLogger(DmsWorkorderConfiguration.class);

    @Bean
    public WfPersistence wfPersistence(@Qualifier("dmsMetaDataSource") ObjectProvider<DataSource> metaDataSource,
                                       WfProperties wfProps) {
        DataSource ds = metaDataSource.getIfAvailable();
        if (ds == null) {
            throw new IllegalStateException(
                    "z-dms-admin 拒绝启动：SQL 审批工单需要元数据库（z-wf ZWF_* 表），"
                            + "但上下文里没有 dmsMetaDataSource — 请把 z.dms.store-enabled 设为 true。");
        }
        JdbcWorkflowPersistence persistence = new JdbcWorkflowPersistence(ds);
        if (wfProps == null || wfProps.isAutoInitializeSchema()) {
            persistence.initialize();
            log.info("z-wf JDBC 持久化已初始化（DataSource = dmsMetaDataSource）");
        }
        return persistence;
    }

    @Bean
    public JdbcWorkOrderStore dmsWorkOrderStore(
            @Qualifier("dmsMetaDataSource") ObjectProvider<DataSource> metaDataSource) {
        DataSource ds = metaDataSource.getIfAvailable();
        if (ds == null) {
            throw new IllegalStateException("z-dms-admin 拒绝启动：工单表 z_dms_workorder 需要 dmsMetaDataSource");
        }
        return new JdbcWorkOrderStore(ds);
    }

    @Bean
    public WorkOrderService dmsWorkOrderService(DmsWorkorderProperties props,
                                                JdbcWorkOrderStore store,
                                                WfRepositoryService repositoryService,
                                                WfRuntimeService runtimeService,
                                                WfTaskService taskService,
                                                SqlExecutor sqlExecutor,
                                                SqlStatementGuard guard,
                                                AuditTrailService auditTrailService,
                                                SlowSqlService slowSqlService) {
        return new WorkOrderService(props, store, repositoryService, runtimeService, taskService,
                sqlExecutor, guard, auditTrailService, slowSqlService);
    }
}
