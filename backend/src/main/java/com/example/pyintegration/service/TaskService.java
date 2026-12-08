package com.example.pyintegration.service;

import com.example.pyintegration.config.PythonProperties;
import com.example.pyintegration.dto.TaskDetailResponse;
import com.example.pyintegration.dto.TaskSubmitRequest;
import com.example.pyintegration.dto.TaskSubmitResponse;
import com.example.pyintegration.exception.BusinessException;
import com.example.pyintegration.exception.PythonCallException;
import com.example.pyintegration.exception.PythonErrorCode;
import com.example.pyintegration.model.TaskRecord;
import com.example.pyintegration.model.TaskStatus;
import com.example.pyintegration.repository.TaskRepository;
import com.example.pyintegration.service.task.PythonTaskHandler;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 方式三：异步任务服务。
 *
 * <p>提交任务后立即返回 taskId，由线程池中的 Worker 执行 Python 调用并回写状态。
 * 状态流转：PENDING → RUNNING → SUCCESS / FAILED / TIMEOUT / CANCELLED。
 */
@Service
public class TaskService {

    private static final Logger log = LoggerFactory.getLogger(TaskService.class);

    /** 退避重试的最大等待时间。 */
    private static final long MAX_BACKOFF_MILLIS = 2000L;

    private final TaskRepository repository;

    private final Map<String, PythonTaskHandler> handlers;

    private final ThreadPoolTaskExecutor executor;

    private final PythonProperties properties;

    private final Map<String, Future<?>> runningFutures = new ConcurrentHashMap<>();

    public TaskService(TaskRepository repository,
                       List<PythonTaskHandler> handlerList,
                       @Qualifier("pythonTaskExecutor") ThreadPoolTaskExecutor executor,
                       PythonProperties properties) {
        this.repository = repository;
        this.handlers = handlerList.stream()
                .collect(Collectors.toUnmodifiableMap(PythonTaskHandler::taskType, Function.identity()));
        this.executor = executor;
        this.properties = properties;
    }

    /** 支持的任务类型列表。 */
    public List<String> supportedTaskTypes() {
        return handlers.keySet().stream().sorted().toList();
    }

    /** 提交任务。 */
    public TaskSubmitResponse submit(TaskSubmitRequest request) {
        String taskType = request.taskType().trim().toUpperCase(Locale.ROOT);
        PythonTaskHandler handler = handlers.get(taskType);
        if (handler == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "不支持的任务类型: " + taskType + "，可选类型: " + String.join(", ", supportedTaskTypes()));
        }

        // 提交前同步校验参数，避免把明显错误的请求丢进队列
        handler.validate(request.payload());

        String businessKey = normalizeBusinessKey(request.businessKey());
        if (businessKey != null) {
            Optional<TaskRecord> existing = repository.findByBusinessKey(businessKey);
            if (existing.isPresent()) {
                log.info("命中幂等键，返回已有任务: businessKey={}, taskId={}", businessKey, existing.get().taskId());
                return toSubmitResponse(existing.get(), true);
            }
        }

        TaskRecord candidate = TaskRecord.pending(
                UUID.randomUUID().toString(),
                taskType,
                businessKey,
                request.payload(),
                properties.getTask().getMaxAttempts(),
                Instant.now());

        TaskRecord stored = repository.saveIfAbsent(candidate);
        if (!stored.taskId().equals(candidate.taskId())) {
            // 并发提交命中了同一个幂等键
            return toSubmitResponse(stored, true);
        }

        // 先登记 Future 再提交：任务极快完成时，runTask 的 finally 会先 remove，
        // 若先提交后登记，就会在 map 中残留一个已结束的 Future
        FutureTask<Void> task = new FutureTask<>(() -> {
            runTask(stored.taskId());
            return null;
        });
        runningFutures.put(stored.taskId(), task);
        try {
            executor.execute(task);
        } catch (RejectedExecutionException ex) {
            runningFutures.remove(stored.taskId());
            repository.update(stored.taskId(),
                    current -> current.withFailure(TaskStatus.FAILED, "QUEUE_FULL", "任务队列已满，请稍后重试", Instant.now()));
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "任务队列已满，请稍后重试");
        }

        log.info("任务已提交: taskId={}, taskType={}, businessKey={}", stored.taskId(), taskType, businessKey);
        return toSubmitResponse(stored, false);
    }

    /** 查询任务详情。 */
    public TaskDetailResponse detail(String taskId) {
        TaskRecord record = repository.findById(taskId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "任务不存在: " + taskId));
        return toDetail(record);
    }

    /** 查询最近的任务列表。 */
    public List<TaskDetailResponse> list(int limit) {
        return repository.findRecent(limit).stream().map(TaskService::toDetail).toList();
    }

    /** 取消任务：PENDING 直接标记取消，RUNNING 中断 Worker 线程。 */
    public TaskDetailResponse cancel(String taskId) {
        TaskRecord record = repository.findById(taskId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "任务不存在: " + taskId));
        if (record.isTerminal()) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "任务已结束，无法取消: " + taskId + "，当前状态: " + record.status());
        }

        repository.update(taskId, current -> current.isTerminal() ? current : current.withCancelled(Instant.now()));
        Future<?> future = runningFutures.remove(taskId);
        if (future != null) {
            future.cancel(true);
        }
        log.info("任务已取消: taskId={}", taskId);
        return detail(taskId);
    }

    private void runTask(String taskId) {
        try {
            TaskRecord record = repository.findById(taskId).orElse(null);
            if (record == null || record.isTerminal()) {
                log.info("任务无需执行（不存在或已结束）: taskId={}", taskId);
                return;
            }

            PythonTaskHandler handler = handlers.get(record.taskType());
            if (handler == null) {
                markFailure(taskId, TaskStatus.FAILED, "UNSUPPORTED_TASK_TYPE",
                        "不支持的任务类型: " + record.taskType());
                return;
            }

            int maxAttempts = Math.max(1, record.maxAttempts());
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                final int currentAttempt = attempt;
                if (isCancelled(taskId)) {
                    return;
                }
                repository.update(taskId, current -> current.isTerminal()
                        ? current
                        : current.withRunning(currentAttempt, Instant.now()));
                if (isCancelled(taskId)) {
                    return;
                }

                try {
                    JsonNode executionResult = handler.execute(record.payload());
                    repository.update(taskId, current -> current.isTerminal()
                            ? current
                            : current.withSuccess(executionResult, Instant.now()));
                    log.info("任务执行成功: taskId={}, attempt={}", taskId, attempt);
                    return;
                } catch (PythonCallException ex) {
                    boolean retry = ex.isRetryable() && attempt < maxAttempts;
                    log.warn("任务执行失败: taskId={}, attempt={}/{}, code={}, retry={}, message={}",
                            taskId, attempt, maxAttempts, ex.getErrorCode(), retry, ex.getMessage());
                    if (!retry) {
                        TaskStatus status = ex.getErrorCode() == PythonErrorCode.TIMEOUT
                                ? TaskStatus.TIMEOUT
                                : TaskStatus.FAILED;
                        markFailure(taskId, status, ex.getErrorCode().name(), ex.getMessage());
                        return;
                    }
                    if (!backoff(attempt)) {
                        markFailure(taskId, TaskStatus.FAILED, PythonErrorCode.INTERRUPTED.name(), "任务被中断");
                        return;
                    }
                } catch (Exception ex) {
                    log.error("任务执行出现未预期异常: taskId={}", taskId, ex);
                    markFailure(taskId, TaskStatus.FAILED, "INTERNAL_ERROR",
                            "任务执行出现未预期异常: " + ex.getClass().getSimpleName());
                    return;
                }
            }
        } finally {
            runningFutures.remove(taskId);
        }
    }

    private boolean isCancelled(String taskId) {
        return repository.findById(taskId)
                .map(current -> current.status() == TaskStatus.CANCELLED)
                .orElse(true);
    }

    private void markFailure(String taskId, TaskStatus status, String errorCode, String message) {
        repository.update(taskId, current -> current.isTerminal()
                ? current
                : current.withFailure(status, errorCode, message, Instant.now()));
    }

    /** 指数退避等待，返回 false 表示线程被中断。 */
    private boolean backoff(int attempt) {
        long base = Math.max(0L, properties.getTask().getRetryBackoff().toMillis());
        long delay = Math.min(base * (1L << (attempt - 1)), MAX_BACKOFF_MILLIS);
        if (delay <= 0L) {
            return true;
        }
        try {
            Thread.sleep(delay);
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static String normalizeBusinessKey(String businessKey) {
        if (businessKey == null) {
            return null;
        }
        String trimmed = businessKey.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static TaskSubmitResponse toSubmitResponse(TaskRecord record, boolean duplicated) {
        return new TaskSubmitResponse(record.taskId(), record.taskType(), record.status(),
                duplicated, record.createdAt());
    }

    private static TaskDetailResponse toDetail(TaskRecord record) {
        return new TaskDetailResponse(
                record.taskId(),
                record.taskType(),
                record.businessKey(),
                record.status(),
                record.attempts(),
                record.maxAttempts(),
                record.createdAt(),
                record.startedAt(),
                record.finishedAt(),
                record.durationMs(),
                record.payload(),
                record.result(),
                record.errorCode(),
                record.errorMessage());
    }
}
