package com.broadcom.springconsulting.springnotes.notes.application.port.in;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.Note;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;

import java.util.List;

public interface CreateNoteUseCase {

    Note execute( CreateNoteCommand command );

    record CreateNoteCommand( String owner, String title, String content, NoteType type, List<String> items ) {

        // Fills in what the caller may leave out. Whether the result is a valid note is Note's decision.
        public CreateNoteCommand {
            type = type == null ? NoteType.TEXT : type;
            items = items == null ? List.of() : items;
        }

    }

}
