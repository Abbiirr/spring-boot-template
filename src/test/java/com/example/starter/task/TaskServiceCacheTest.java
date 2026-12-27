package com.example.starter.task;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaskServiceCacheTest {
    private final TaskRepository repository = mock(TaskRepository.class);
    private final TaskCache cache = mock(TaskCache.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<TaskCache> provider = mock(ObjectProvider.class);


    TaskServiceCacheTest() {
        when(provider.getIfAvailable()).thenReturn(cache);
        // The service is constructed after the provider is configured in each test.
    }

    private TaskService configuredService() {
        return new TaskService(repository, provider);
    }

    @AfterEach
    void cleanup() {
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void hitAvoidsDatabase() {
        var response = new TaskResponse(1, "cached");
        when(cache.get(1)).thenReturn(Optional.of(response));
        assertEquals(response, configuredService().get(1));
        verifyNoInteractions(repository);
    }

    @Test
    void missLoadsAndFillsOnlyAfterCommit() {
        Task task = mock(Task.class);
        var response = new TaskResponse(1, "database");
        when(cache.generation(1)).thenReturn(Optional.of("token"));
        when(repository.findById(1L)).thenReturn(Optional.of(task));
        when(task.response()).thenReturn(response);
        TransactionSynchronizationManager.initSynchronization();
        assertEquals(response, configuredService().get(1));
        verify(cache, never()).put(any(), anyString());
        TransactionSynchronizationManager.getSynchronizations().forEach(s -> s.afterCommit());
        verify(cache).put(response, "token");
    }

    @Test
    void missingGenerationFallsBackWithoutCaching() {
        Task task = mock(Task.class);
        when(repository.findById(1L)).thenReturn(Optional.of(task));
        when(task.response()).thenReturn(new TaskResponse(1, "database"));
        assertEquals("database", configuredService().get(1).title());
        verify(cache, never()).put(any(), anyString());
    }

    @Test
    void updateEvictsOnlyAfterCommit() {
        Task task = mock(Task.class);
        when(repository.findById(1L)).thenReturn(Optional.of(task));
        TransactionSynchronizationManager.initSynchronization();
        configuredService().update(1, " updated ");
        verify(task).rename("updated");
        verify(cache, never()).evict(1);
        TransactionSynchronizationManager.getSynchronizations().forEach(s -> s.afterCommit());
        verify(cache).evict(1);
    }

    @Test
    void rollbackDoesNotEvict() {
        Task task = mock(Task.class);
        when(repository.findById(1L)).thenReturn(Optional.of(task));
        TransactionSynchronizationManager.initSynchronization();
        configuredService().update(1, "updated");
        TransactionSynchronizationManager.getSynchronizations().forEach(s ->
                s.afterCompletion(org.springframework.transaction.support.TransactionSynchronization.STATUS_ROLLED_BACK));
        verify(cache, never()).evict(1);
    }
}
