package com.zifang.z.dms.admin.masked;

import com.zifang.z.dms.core.explorer.DmsConnectionProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 脱敏查询台装配。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DmsMaskedQueryProperties.class)
public class DmsMaskedQueryConfiguration {

    @Bean
    public MaskedQueryService dmsMaskedQueryService(DmsMaskedQueryProperties props,
                                                    DmsConnectionProvider connectionProvider) {
        return new MaskedQueryService(props, connectionProvider);
    }
}
