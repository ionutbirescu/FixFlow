package com.fixflow.write.config;

import com.fixflow.write.logging.MdcTaskDecorator;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * The bounded pool for parallel uploads (core 4, max 8, queue 50). Request threads hand the slow part of an
 * upload (writing the file, the transaction) to this pool, so a burst of large uploads can't take every
 * Tomcat thread, and anything past what the pool can hold is refused right away instead of piling up.
 */
@Configuration
@EnableConfigurationProperties(UploadPoolProperties.class)
public class UploadExecutorConfig {

    public static final String UPLOAD_EXECUTOR = "uploadExecutor";

    @Bean(name = UPLOAD_EXECUTOR)
    ThreadPoolTaskExecutor uploadExecutor(UploadPoolProperties pool) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(pool.coreSize());
        executor.setMaxPoolSize(pool.maxSize());
        executor.setQueueCapacity(pool.queueCapacity());
        executor.setThreadNamePrefix("upload-");
        executor.setTaskDecorator(new MdcTaskDecorator()); // keep the request ID in the upload's log lines
        // On shutdown, finish the uploads already accepted so their 202 isn't a lie
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }
}
