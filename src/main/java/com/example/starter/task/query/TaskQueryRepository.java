package com.example.starter.task.query;

import com.example.starter.task.Task;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.ParameterExpression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Repository
@RequiredArgsConstructor
class TaskQueryRepository {
    private final EntityManager entities;

    @Transactional(readOnly = true)
    public List<TaskRow> find(long after, String title, int limit) {
        CriteriaBuilder cb = entities.getCriteriaBuilder();
        CriteriaQuery<TaskRow> page = cb.createQuery(TaskRow.class);
        Root<Task> task = page.from(Task.class);
        Path<Long> taskId = task.<Long>get("id");
        Path<String> taskTitle = task.<String>get("title");
        ParameterExpression<String> filter = cb.parameter(String.class);

        Predicate matches = cb.greaterThan(taskId, after);
        if (title != null) {
            // LOCATE matches literal text. LIKE wildcards and their escaping differ between databases.
            matches = cb.and(matches, cb.greaterThan(cb.locate(cb.lower(taskTitle), cb.lower(filter)), 0));
        }
        page.select(cb.construct(TaskRow.class, taskId, taskTitle)).where(matches).orderBy(cb.asc(taskId));

        TypedQuery<TaskRow> query = entities.createQuery(page).setMaxResults(limit);
        if (title != null) query.setParameter(filter, title);
        return query.getResultList();
    }
}
