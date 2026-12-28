package com.example.starter.task;

record TaskResponse(long id, String title, long version) {
    TaskResponse(long id, String title) {
        this(id, title, 0);
    }
}
