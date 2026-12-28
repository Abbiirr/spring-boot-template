package com.example.starter.jobs;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;

interface TaskDailySnapshotRepository extends JpaRepository<TaskDailySnapshot, LocalDate> {}
