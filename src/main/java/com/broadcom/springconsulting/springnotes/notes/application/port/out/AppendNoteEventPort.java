package com.broadcom.springconsulting.springnotes.notes.application.port.out;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteEvent;

public interface AppendNoteEventPort {

    // expectedVersion is the version of the history the event was decided on. Throws
    // ConcurrentNoteChangeException if the note is no longer at that version.
    void append( NoteEvent event, String owner, long expectedVersion );

}
