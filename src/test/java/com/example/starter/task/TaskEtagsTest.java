package com.example.starter.task;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class TaskEtagsTest {
    @Test
    void supportsStrongListsAndWildcard() {
        assertTrue(TaskEtags.matches(null, 3));
        assertTrue(TaskEtags.matches("*", 3));
        assertTrue(TaskEtags.matches("\"1\", W/\"3\", \"3\"", 3));
        assertFalse(TaskEtags.matches("W/\"3\"", 3));
        assertFalse(TaskEtags.matches("\"2\"", 3));
    }

    @Test
    void rejectsMalformedHeaders() {
        assertThrows(ResponseStatusException.class, () -> TaskEtags.matches("", 3));
        assertThrows(ResponseStatusException.class, () -> TaskEtags.matches("\"3\",", 3));
        assertThrows(ResponseStatusException.class, () -> TaskEtags.matches("* , \"3\"", 3));
    }
}
