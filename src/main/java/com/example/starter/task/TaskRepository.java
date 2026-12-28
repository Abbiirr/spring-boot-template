package com.example.starter.task;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

interface TaskRepository extends JpaRepository<Task, Long> {
    /** Selects only the identifier column. */
    interface TaskId {
        Long getId();
    }

    List<TaskId> findAllByOrderByIdDesc(Limit limit);
}
