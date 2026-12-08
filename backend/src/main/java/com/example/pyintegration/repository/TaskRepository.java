package com.example.pyintegration.repository;

import com.example.pyintegration.model.TaskRecord;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * 任务存储抽象。示例使用内存实现，生产环境可替换为 MySQL 任务表或 Redis。
 */
public interface TaskRepository {

    /**
     * 保存任务；若 businessKey 已存在，则返回已存在的任务记录（用于幂等）。
     */
    TaskRecord saveIfAbsent(TaskRecord record);

    Optional<TaskRecord> findById(String taskId);

    Optional<TaskRecord> findByBusinessKey(String businessKey);

    /**
     * 原子更新任务状态。
     *
     * @param taskId  任务 ID
     * @param updater 基于当前记录生成新记录
     */
    void update(String taskId, UnaryOperator<TaskRecord> updater);

    /** 按创建时间倒序返回最近的若干任务。 */
    List<TaskRecord> findRecent(int limit);
}
