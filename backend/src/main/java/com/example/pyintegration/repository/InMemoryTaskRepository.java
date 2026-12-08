package com.example.pyintegration.repository;

import com.example.pyintegration.model.TaskRecord;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * 基于 {@link ConcurrentHashMap} 的内存任务存储。
 *
 * <p>仅用于示例与单元测试；生产环境请替换为数据库实现并保留同一接口。
 */
@Repository
public class InMemoryTaskRepository implements TaskRepository {

    private final Map<String, TaskRecord> tasks = new ConcurrentHashMap<>();

    private final Map<String, String> businessKeyIndex = new ConcurrentHashMap<>();

    @Override
    public TaskRecord saveIfAbsent(TaskRecord record) {
        if (record.businessKey() != null) {
            String existingTaskId = businessKeyIndex.putIfAbsent(record.businessKey(), record.taskId());
            if (existingTaskId != null) {
                TaskRecord existing = tasks.get(existingTaskId);
                if (existing != null) {
                    return existing;
                }
            }
        }
        TaskRecord previous = tasks.putIfAbsent(record.taskId(), record);
        return previous != null ? previous : record;
    }

    @Override
    public Optional<TaskRecord> findById(String taskId) {
        return Optional.ofNullable(tasks.get(taskId));
    }

    @Override
    public Optional<TaskRecord> findByBusinessKey(String businessKey) {
        if (businessKey == null) {
            return Optional.empty();
        }
        String taskId = businessKeyIndex.get(businessKey);
        return taskId == null ? Optional.empty() : Optional.ofNullable(tasks.get(taskId));
    }

    @Override
    public void update(String taskId, UnaryOperator<TaskRecord> updater) {
        tasks.computeIfPresent(taskId, (id, current) -> updater.apply(current));
    }

    @Override
    public List<TaskRecord> findRecent(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return tasks.values().stream()
                .sorted(Comparator.comparing(TaskRecord::createdAt).reversed())
                .limit(safeLimit)
                .toList();
    }
}
