package com.broadcom.springconsulting.springnotes.notes.application.port.out;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.Note;

public interface SaveNotePort {

    void saveNote( Note note, String owner );

}
