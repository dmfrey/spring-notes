package com.broadcom.springconsulting.springnotes.notes.application.port.out;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteDetails;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoadNoteDetailsPort {

    Optional<NoteDetails> loadById( UUID id );

    List<NoteDetails> loadAll( UUID after, int limit );

}
