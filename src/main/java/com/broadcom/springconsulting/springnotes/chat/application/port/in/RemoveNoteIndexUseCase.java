package com.broadcom.springconsulting.springnotes.chat.application.port.in;

import java.util.UUID;

/** Drops a note's search-index entry. A no-op if it was never indexed. */
public interface RemoveNoteIndexUseCase {

    void execute( RemoveNoteIndexCommand command );

    record RemoveNoteIndexCommand( UUID noteId ) {}

}
