package com.example.pyintegration.service;

import com.example.pyintegration.config.PythonProperties;
import com.example.pyintegration.dto.TaskDetailResponse;
import com.example.pyintegration.dto.TaskSubmitRequest;
import com.example.pyintegration.dto.TaskSubmitResponse;
import com.example.pyintegration.exception.BusinessException;
import com.example.pyintegration.exception.PythonCallException;
import com.example.pyintegration.exception.PythonErrorCode;
import com.example.pyintegration.model.TaskStatus;
import com.example.pyintegration.repository.InMemoryTaskRepository;
import com.example.pyintegration.service.task.PythonTaskHandler;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 方式三单元测试：任务状态机、重试、幂等、取消、队列拒绝。
 */
class TaskServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final InMemoryTaskRepository repository = new InMemoryTaskRepository();

    private ThreadPoolTaskExecutor executor;

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.shutdown();
        }
    }

    @Test
    @DisplayName("成功任务：PENDING → RUNNING → SUCCESS")
    void shouldCompleteTaskSuccessfully() throws InterruptedException {
        TaskService service = newService(handler("DEMO", payload -> objectMapper.createObjectNode().put("ok", true)));

        TaskSubmitResponse submitted = service.submit(new TaskSubmitRequest("DEMO", payload(), null));
        assertEquals(TaskStatus.PENDING, submitted.status());
        assertFalse(submitted.duplicated());

        TaskDetailResponse detail = awaitTerminal(service, submitted.taskId());
        assertEquals(TaskStatus.SUCCESS, detail.status());
        assertEquals(1, detail.attempts());
        assertTrue(detail.result().get("ok").asBoolean());
        assertNotEquals(null, detail.finishedAt());
    }

    @Test
    @DisplayName("可重试异常：重试后成功，记录尝试次数")
    void shouldRetryThenSucceed() throws InterruptedException {
        AtomicInteger counter = new AtomicInteger();
        TaskService service = newService(handler("DEMO", payload -> {
            if (counter.incrementAndGet() < 3) {
                throw new PythonCallException(PythonErrorCode.SERVICE_UNAVAILABLE, true, "临时故障");
            }
            return objectMapper.createObjectNode().put("ok", true);
        }));

        TaskSubmitResponse submitted = service.submit(new TaskSubmitRequest("DEMO", payload(), null));
        TaskDetailResponse detail = awaitTerminal(service, submitted.taskId());

        assertEquals(TaskStatus.SUCCESS, detail.status());
        assertEquals(3, detail.attempts());
        assertEquals(3, counter.get());
    }

    @Test
    @DisplayName("不可重试异常：直接失败，不重试")
    void shouldFailWithoutRetry() throws InterruptedException {
        AtomicInteger counter = new AtomicInteger();
        TaskService service = newService(handler("DEMO", payload -> {
            counter.incrementAndGet();
            throw new PythonCallException(PythonErrorCode.BUSINESS_ERROR, false, "参数错误");
        }));

        TaskSubmitResponse submitted = service.submit(new TaskSubmitRequest("DEMO", payload(), null));
        TaskDetailResponse detail = awaitTerminal(service, submitted.taskId());

        assertEquals(TaskStatus.FAILED, detail.status());
        assertEquals(1, detail.attempts());
        assertEquals(1, counter.get());
        assertEquals("BUSINESS_ERROR", detail.errorCode());
        assertEquals("参数错误", detail.errorMessage());
    }

    @Test
    @DisplayName("超时异常：状态标记为 TIMEOUT")
    void shouldMarkTimeoutStatus() throws InterruptedException {
        TaskService service = newService(handler("DEMO", payload -> {
            throw new PythonCallException(PythonErrorCode.TIMEOUT, false, "执行超时");
        }));

        TaskSubmitResponse submitted = service.submit(new TaskSubmitRequest("DEMO", payload(), null));
        TaskDetailResponse detail = awaitTerminal(service, submitted.taskId());

        assertEquals(TaskStatus.TIMEOUT, detail.status());
        assertEquals("TIMEOUT", detail.errorCode());
    }

    @Test
    @DisplayName("不支持的任务类型：提交时直接返回 400")
    void shouldRejectUnsupportedTaskType() {
        TaskService service = newService(handler("DEMO", payload -> objectMapper.createObjectNode()));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.submit(new TaskSubmitRequest("UNKNOWN", payload(), null)));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
    }

    @Test
    @DisplayName("幂等键：重复提交返回已有任务")
    void shouldReturnExistingTaskForSameBusinessKey() {
        TaskService service = newService(handler("DEMO", payload -> objectMapper.createObjectNode().put("ok", true)));

        TaskSubmitResponse first = service.submit(new TaskSubmitRequest("DEMO", payload(), "order-1001"));
        TaskSubmitResponse second = service.submit(new TaskSubmitRequest("DEMO", payload(), "order-1001"));

        assertEquals(first.taskId(), second.taskId());
        assertTrue(second.duplicated());
    }

    @Test
    @DisplayName("取消运行中的任务：状态变为 CANCELLED")
    void shouldCancelRunningTask() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        TaskService service = newService(handler("DEMO", payload -> {
            started.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new PythonCallException(PythonErrorCode.INTERRUPTED, false, "任务被中断");
            }
            return objectMapper.createObjectNode().put("ok", true);
        }));

        TaskSubmitResponse submitted = service.submit(new TaskSubmitRequest("DEMO", payload(), null));
        assertTrue(started.await(5, TimeUnit.SECONDS), "任务应在 5 秒内开始执行");

        TaskDetailResponse cancelled = service.cancel(submitted.taskId());
        release.countDown();

        assertEquals(TaskStatus.CANCELLED, cancelled.status());
        assertEquals(TaskStatus.CANCELLED, service.detail(submitted.taskId()).status());
    }

    @Test
    @DisplayName("队列已满：提交时返回 429")
    void shouldRejectWhenQueueIsFull() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        executor = newExecutor(1, 1, 1);
        TaskService service = new TaskService(repository, List.of(handler("DEMO", payload -> {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return objectMapper.createObjectNode();
        })), executor, properties(3));

        TaskSubmitResponse first = service.submit(new TaskSubmitRequest("DEMO", payload(), null));
        TaskSubmitResponse second = service.submit(new TaskSubmitRequest("DEMO", payload(), null));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.submit(new TaskSubmitRequest("DEMO", payload(), null)));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, exception.getStatus());

        release.countDown();
        assertEquals(TaskStatus.SUCCESS, awaitTerminal(service, first.taskId()).status());
        assertEquals(TaskStatus.SUCCESS, awaitTerminal(service, second.taskId()).status());
    }

    private TaskService newService(PythonTaskHandler handler) {
        executor = newExecutor(2, 4, 100);
        return new TaskService(repository, List.of(handler), executor, properties(3));
    }

    private PythonProperties properties(int maxAttempts) {
        PythonProperties properties = new PythonProperties();
        properties.getTask().setMaxAttempts(maxAttempts);
        properties.getTask().setRetryBackoff(Duration.ofMillis(1));
        return properties;
    }

    private ThreadPoolTaskExecutor newExecutor(int core, int max, int queueCapacity) {
        ThreadPoolTaskExecutor taskExecutor = new ThreadPoolTaskExecutor();
        taskExecutor.setCorePoolSize(core);
        taskExecutor.setMaxPoolSize(max);
        taskExecutor.setQueueCapacity(queueCapacity);
        taskExecutor.setThreadNamePrefix("test-py-task-");
        taskExecutor.initialize();
        return taskExecutor;
    }

    private PythonTaskHandler handler(String taskType, Function<JsonNode, JsonNode> function) {
        return new PythonTaskHandler() {
            @Override
            public String taskType() {
                return taskType;
            }

            @Override
            public void validate(JsonNode payload) {
                // 测试中不做额外校验
            }

            @Override
            public JsonNode execute(JsonNode payload) {
                return function.apply(payload);
            }
        };
    }

    private JsonNode payload() {
        return objectMapper.createObjectNode().put("value", 1);
    }

    private TaskDetailResponse awaitTerminal(TaskService service, String taskId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            TaskDetailResponse detail = service.detail(taskId);
            if (detail.status().isTerminal()) {
                return detail;
            }
            Thread.sleep(20);
        }
        return service.detail(taskId);
    }
}
