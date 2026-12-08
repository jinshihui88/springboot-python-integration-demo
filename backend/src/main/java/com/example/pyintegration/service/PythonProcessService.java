package com.example.pyintegration.service;

import com.example.pyintegration.config.PythonProperties;
import com.example.pyintegration.exception.PythonCallException;
import com.example.pyintegration.exception.PythonErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 方式一：通过 {@link ProcessBuilder} 启动本地 Python 进程执行脚本。
 *
 * <p>约定：
 * <ul>
 *     <li>请求 JSON 通过标准输入传入（避免命令行长度限制与参数注入）；</li>
 *     <li>脚本标准输出只写结果 JSON，调试日志写标准错误；</li>
 *     <li>退出码 0 表示成功；非 0 时若 stdout 是 {@code {"status":"error","message":...}} 视为业务错误。</li>
 * </ul>
 */
@Service
public class PythonProcessService {

    private static final Logger log = LoggerFactory.getLogger(PythonProcessService.class);

    /** 单次调用允许的最大输出字节数，防止异常脚本撑爆内存。 */
    private static final int MAX_OUTPUT_BYTES = 8 * 1024 * 1024;

    /** 进程退出后等待输出流读取完成的最长时间。 */
    private static final Duration STREAM_JOIN_TIMEOUT = Duration.ofSeconds(5);

    private static final int MAX_MESSAGE_LENGTH = 500;

    private final ObjectMapper objectMapper;

    private final PythonProperties properties;

    private final ScriptPathResolver scriptResolver;

    public PythonProcessService(ObjectMapper objectMapper,
                                PythonProperties properties,
                                ScriptPathResolver scriptResolver) {
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.scriptResolver = scriptResolver;
    }

    /** 使用配置中的默认超时执行脚本。 */
    public JsonNode execute(String scriptName, JsonNode payload) {
        return execute(scriptName, payload, properties.getProcess().getTimeout());
    }

    /**
     * 执行指定 Python 脚本。
     *
     * @param scriptName 脚本文件名，例如 {@code calculate.py}
     * @param payload    传给脚本的 JSON 参数
     * @param timeout    执行超时时间
     * @return 脚本标准输出解析后的 JSON
     */
    public JsonNode execute(String scriptName, JsonNode payload, Duration timeout) {
        Path script = scriptResolver.resolve(scriptName);
        Path executable = Paths.get(properties.getExecutable());
        if (!Files.isRegularFile(executable)) {
            throw new PythonCallException(PythonErrorCode.SCRIPT_ERROR, false,
                    "Python 解释器不存在: " + executable + "，请检查 python.executable 配置");
        }

        String requestJson = (payload == null || payload.isNull()) ? "{}" : payload.toString();
        Duration effectiveTimeout = timeout != null ? timeout : properties.getProcess().getTimeout();

        ProcessBuilder builder = new ProcessBuilder(executable.toString(), "-u", script.toString());
        builder.directory(script.getParent().toFile());
        builder.redirectErrorStream(false);
        builder.environment().put("PYTHONIOENCODING", "utf-8");
        builder.environment().put("PYTHONUTF8", "1");

        long startNanos = System.nanoTime();
        Process process = null;
        ExecutorService ioPool = Executors.newFixedThreadPool(3, new IoThreadFactory());
        try {
            process = builder.start();
            final Process running = process;

            // 三个 IO 任务并发执行，避免子进程因管道缓冲区写满而阻塞
            Future<StreamContent> stdoutFuture = ioPool.submit(() -> read(running.getInputStream()));
            Future<StreamContent> stderrFuture = ioPool.submit(() -> read(running.getErrorStream()));
            ioPool.submit(() -> write(running.getOutputStream(), requestJson));

            boolean exited = process.waitFor(effectiveTimeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!exited) {
                destroy(process);
                // 超时默认不重试：长任务可能已产生部分副作用，重复执行风险高于收益
                throw new PythonCallException(PythonErrorCode.TIMEOUT, false,
                        "Python 脚本执行超时（超过 " + effectiveTimeout.toSeconds() + " 秒）: " + script.getFileName());
            }

            StreamContent stdout = await(stdoutFuture);
            StreamContent stderr = await(stderrFuture);
            int exitCode = process.exitValue();
            long costMs = (System.nanoTime() - startNanos) / 1_000_000;
            log.info("Python 脚本执行完成: script={}, exitCode={}, costMs={}", script.getFileName(), exitCode, costMs);

            return interpret(exitCode, stdout, stderr, script);
        } catch (InterruptedException ex) {
            destroy(process);
            Thread.currentThread().interrupt();
            throw new PythonCallException(PythonErrorCode.INTERRUPTED, false, "Python 调用被中断", ex);
        } catch (IOException ex) {
            throw new PythonCallException(PythonErrorCode.SCRIPT_ERROR, false,
                    "启动 Python 进程失败: " + ex.getMessage(), ex);
        } finally {
            ioPool.shutdownNow();
            if (process != null && process.isAlive()) {
                destroy(process);
            }
        }
    }

    private JsonNode interpret(int exitCode, StreamContent stdout, StreamContent stderr, Path script) {
        String output = stdout.text().trim();
        if (stdout.truncated()) {
            throw new PythonCallException(PythonErrorCode.INVALID_OUTPUT, false,
                    "Python 脚本输出超过上限 " + MAX_OUTPUT_BYTES + " 字节: " + script.getFileName());
        }

        JsonNode node = parseJson(output);
        if (exitCode == 0) {
            if (node == null || !node.isObject()) {
                throw new PythonCallException(PythonErrorCode.INVALID_OUTPUT, false,
                        "Python 脚本输出不是 JSON 对象: " + abbreviate(output));
            }
            return node;
        }

        // 非 0 退出码：优先使用脚本返回的结构化错误信息
        if (node != null && node.hasNonNull("message")) {
            throw new PythonCallException(PythonErrorCode.BUSINESS_ERROR, false, node.get("message").asText());
        }
        throw new PythonCallException(PythonErrorCode.SCRIPT_ERROR, false,
                "Python 脚本异常退出（exitCode=" + exitCode + "）: " + abbreviate(stderr.text()));
    }

    private JsonNode parseJson(String text) {
        if (text.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.readTree(text);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private StreamContent read(InputStream input) {
        try (InputStream in = input) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            boolean truncated = false;
            int read;
            while ((read = in.read(chunk)) != -1) {
                if (buffer.size() + read > MAX_OUTPUT_BYTES) {
                    // 继续读取以避免子进程阻塞，但不再累积内容
                    truncated = true;
                } else {
                    buffer.write(chunk, 0, read);
                }
            }
            return new StreamContent(buffer.toString(StandardCharsets.UTF_8), truncated);
        } catch (IOException ex) {
            // 进程被强制结束时读取可能中断，忽略即可
            return new StreamContent("", false);
        }
    }

    private void write(OutputStream output, String json) {
        try (OutputStream out = output) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (IOException ex) {
            // 进程可能已提前退出，属于正常情况
            log.debug("写入 Python 标准输入失败: {}", ex.getMessage());
        }
    }

    private StreamContent await(Future<StreamContent> future) {
        try {
            return future.get(STREAM_JOIN_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            throw new PythonCallException(PythonErrorCode.TIMEOUT, false, "读取 Python 输出超时", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PythonCallException(PythonErrorCode.INTERRUPTED, false, "读取 Python 输出被中断", ex);
        } catch (ExecutionException ex) {
            throw new PythonCallException(PythonErrorCode.SCRIPT_ERROR, false,
                    "读取 Python 输出失败: " + ex.getCause(), ex);
        }
    }

    private void destroy(Process process) {
        if (process == null) {
            return;
        }
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        try {
            process.waitFor(5, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= MAX_MESSAGE_LENGTH ? trimmed : trimmed.substring(0, MAX_MESSAGE_LENGTH) + "...";
    }

    private record StreamContent(String text, boolean truncated) {
    }

    private static final class IoThreadFactory implements ThreadFactory {

        private final AtomicInteger counter = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "py-io-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        }
    }
}
