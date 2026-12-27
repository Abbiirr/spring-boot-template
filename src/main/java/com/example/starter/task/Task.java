package com.example.starter.task;

import jakarta.persistence.*;

@Entity
@Table(name = "tasks")
class Task {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String title;

    protected Task() {}

    Task(String title) {
        this.title = title;
    }

    void rename(String title) {
        this.title = title;
    }

    TaskResponse response() {
        return new TaskResponse(id, title);
    }
}
