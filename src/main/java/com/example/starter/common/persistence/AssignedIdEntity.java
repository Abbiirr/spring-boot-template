package com.example.starter.common.persistence;

import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

/**
 * Base for entities whose identifier comes from outside, such as an event ID. Spring Data would merge
 * them, which reads first and overwrites an existing row. Saving a new instance of this type always
 * inserts, so a duplicate identifier fails on the primary key.
 */
@MappedSuperclass
public abstract class AssignedIdEntity<ID> implements Persistable<ID> {
    @Transient
    private boolean stored;

    @Override
    public boolean isNew() {
        return !stored;
    }

    @PostLoad
    @PostPersist
    void markStored() {
        stored = true;
    }
}
