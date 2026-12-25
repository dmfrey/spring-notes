package com.broadcom.springconsulting.springnotes.notes.application.port.out;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteHistory;

import java.util.UUID;

public interface LoadNoteEventsPort {

    // Empty when there is no such note or it belongs to someone else.
    NoteHistory loadEvents( UUID noteId, String owner );

}
