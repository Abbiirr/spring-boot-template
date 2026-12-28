package com.example.starter.task;

import jakarta.persistence.*;

/** Public only so that the query subpackage can name the type. Its behavior stays internal to this package. */
@Entity
@Table(name = "tasks")
public class Task {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String title;

    @Version
    @Column(nullable = false)
    private long version;

    protected Task() {}

    Task(String title) {
        this.title = title;
    }

    void rename(String title) {
        this.title = title;
    }

    TaskResponse response() {
        return new TaskResponse(id, title, version);
    }
}
