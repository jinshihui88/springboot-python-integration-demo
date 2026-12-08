package com.example.pyintegration;

import com.example.pyintegration.config.PythonProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * 应用启动类。
 *
 * <p>本项目演示 Spring Boot 调用 Python 的三种方式：
 * <ol>
 *     <li>ProcessBuilder 启动本地 Python 进程；</li>
 *     <li>HTTP/REST 调用独立的 Python FastAPI 服务；</li>
 *     <li>内置线程池任务队列 + Python Worker 异步处理。</li>
 * </ol>
 */
@SpringBootApplication
@EnableConfigurationProperties(PythonProperties.class)
public class PythonIntegrationApplication {

    public static void main(String[] args) {
        SpringApplication.run(PythonIntegrationApplication.class, args);
    }
}
