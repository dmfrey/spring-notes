package com.broadcom.springconsulting.springnotes.notes.application.domain.model;

import java.util.UUID;

// The note changed after it was read, so whatever was decided from that reading no longer holds.
public class ConcurrentNoteChangeException extends RuntimeException {

    public ConcurrentNoteChangeException( UUID noteId, long expectedVersion, Throwable cause ) {
        super( "Note " + noteId + " has changed since version " + expectedVersion, cause );
    }

}
