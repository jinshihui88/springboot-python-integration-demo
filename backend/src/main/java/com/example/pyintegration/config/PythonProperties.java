package com.example.pyintegration.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Python 集成相关配置，前缀 {@code python}。
 */
@Validated
@ConfigurationProperties(prefix = "python")
public class PythonProperties {

    /**
     * Python 解释器绝对路径，例如 {@code C:/Python315/python.exe} 或 {@code /usr/bin/python3}。
     */
    @NotBlank
    private String executable;

    /**
     * Python 脚本目录，支持绝对路径或相对路径。
     */
    @NotBlank
    private String scriptsDir = "../python/scripts";

    @Valid
    @NotNull
    private Process process = new Process();

    @Valid
    @NotNull
    private Service service = new Service();

    @Valid
    @NotNull
    private Task task = new Task();

    public String getExecutable() {
        return executable;
    }

    public void setExecutable(String executable) {
        this.executable = executable;
    }

    public String getScriptsDir() {
        return scriptsDir;
    }

    public void setScriptsDir(String scriptsDir) {
        this.scriptsDir = scriptsDir;
    }

    public Process getProcess() {
        return process;
    }

    public void setProcess(Process process) {
        this.process = process;
    }

    public Service getService() {
        return service;
    }

    public void setService(Service service) {
        this.service = service;
    }

    public Task getTask() {
        return task;
    }

    public void setTask(Task task) {
        this.task = task;
    }

    /** 方式一：进程调用配置。 */
    public static class Process {

        @NotNull
        private Duration timeout = Duration.ofSeconds(30);

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }
    }

    /** 方式二：Python HTTP 服务配置。 */
    public static class Service {

        @NotBlank
        private String baseUrl = "http://127.0.0.1:8000";

        @NotNull
        private Duration connectTimeout = Duration.ofSeconds(2);

        @NotNull
        private Duration readTimeout = Duration.ofSeconds(15);

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public Duration getConnectTimeout() {
            return connectTimeout;
        }

        public void setConnectTimeout(Duration connectTimeout) {
            this.connectTimeout = connectTimeout;
        }

        public Duration getReadTimeout() {
            return readTimeout;
        }

        public void setReadTimeout(Duration readTimeout) {
            this.readTimeout = readTimeout;
        }
    }

    /** 方式三：异步任务线程池配置。 */
    public static class Task {

        @Min(1)
        private int corePoolSize = 2;

        @Min(1)
        private int maxPoolSize = 4;

        @Min(1)
        private int queueCapacity = 100;

        @Min(1)
        private int maxAttempts = 3;

        @NotNull
        private Duration retryBackoff = Duration.ofMillis(200);

        public int getCorePoolSize() {
            return corePoolSize;
        }

        public void setCorePoolSize(int corePoolSize) {
            this.corePoolSize = corePoolSize;
        }

        public int getMaxPoolSize() {
            return maxPoolSize;
        }

        public void setMaxPoolSize(int maxPoolSize) {
            this.maxPoolSize = maxPoolSize;
        }

        public int getQueueCapacity() {
            return queueCapacity;
        }

        public void setQueueCapacity(int queueCapacity) {
            this.queueCapacity = queueCapacity;
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public Duration getRetryBackoff() {
            return retryBackoff;
        }

        public void setRetryBackoff(Duration retryBackoff) {
            this.retryBackoff = retryBackoff;
        }
    }
}
