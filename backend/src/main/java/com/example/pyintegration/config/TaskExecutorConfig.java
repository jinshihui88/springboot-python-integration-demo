package com.example.pyintegration.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 方式三：异步任务执行器。
 *
 * <p>示例使用内存队列代替 Redis Streams / RabbitMQ，结构与生产一致：
 * 提交任务立即返回 taskId，由 Worker 线程执行 Python 调用并回写状态。
 * 队列满时使用 AbortPolicy 拒绝，由上层返回 429，避免阻塞 HTTP 请求线程。
 */
@Configuration
public class TaskExecutorConfig {

    @Bean(name = "pythonTaskExecutor")
    public ThreadPoolTaskExecutor pythonTaskExecutor(PythonProperties properties) {
        PythonProperties.Task task = properties.getTask();

        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(task.getCorePoolSize());
        executor.setMaxPoolSize(task.getMaxPoolSize());
        executor.setQueueCapacity(task.getQueueCapacity());
        executor.setThreadNamePrefix("py-task-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
