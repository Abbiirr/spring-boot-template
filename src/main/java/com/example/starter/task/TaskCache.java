package com.example.starter.task;

import java.util.Optional;

interface TaskCache {
    Optional<TaskResponse> get(long id);
    Optional<String> generation(long id);
    void put(TaskResponse task, String generation);
    void evict(long id);
}
