package io.github.cassiocintra.ai_triage.config;

import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class BackgroundConfig {

    private static final int MAX_WAITING = 20;

    @Bean
    ThreadPoolTaskExecutor suggestionExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(MAX_WAITING);
        executor.setThreadNamePrefix("suggestion-");
        executor.setAcceptTasksAfterContextClose(true);
        executor.setTaskDecorator(BackgroundConfig::keepingLogContext);
        return executor;
    }

    private static Runnable keepingLogContext(Runnable task) {
        var context = MDC.getCopyOfContextMap();
        return () -> {
            if (context != null) MDC.setContextMap(context);
            try {
                task.run();
            } finally {
                MDC.clear();
            }
        };
    }
}
