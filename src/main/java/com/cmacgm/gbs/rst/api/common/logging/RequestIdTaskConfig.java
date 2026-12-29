package com.cmacgm.gbs.rst.api.common.logging;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;

@Configuration
public class RequestIdTaskConfig {

    /** Spring applies this to its task executor, which streams the database backup. */
    @Bean
    TaskDecorator requestIdTaskDecorator() {
        return RequestId::carry;
    }
}
