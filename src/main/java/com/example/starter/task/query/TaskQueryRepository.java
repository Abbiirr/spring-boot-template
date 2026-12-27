package com.example.starter.task.query;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
class TaskQueryRepository {
    private final JdbcClient jdbc;

    TaskQueryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<TaskRow> find(long after, String title, int limit) {
        String sql = "SELECT id, title FROM tasks WHERE id > :after";
        if (title != null) sql += " AND title ILIKE :title ESCAPE '!'";
        sql += " ORDER BY id ASC LIMIT :limit";
        var query = jdbc.sql(sql).param("after", after).param("limit", limit);
        if (title != null) {
            String pattern = title.replace("!", "!!").replace("%", "!%").replace("_", "!_");
            query = query.param("title", "%" + pattern + "%");
        }
        return query.query((rs, rowNum) -> new TaskRow(rs.getLong("id"), rs.getString("title"))).list();
    }
}
