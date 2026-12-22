package com.broadcom.springconsulting.springnotes.chat.application.port.in;

import java.util.UUID;

/**
 * Brings one note's search-index entry in line with the note as it exists now: (re)indexes it, or
 * drops the entry if the note is gone. Idempotent and order-independent by design - callers react
 * to "something changed about note X" notifications that may arrive late, duplicated or out of
 * order, so the use case always re-reads current state rather than trusting any event payload.
 */
public interface SyncNoteIndexUseCase {

    void execute( SyncNoteIndexCommand command );

    record SyncNoteIndexCommand( UUID noteId ) {}

}
