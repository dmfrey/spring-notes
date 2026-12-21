package com.broadcom.springconsulting.springnotes.notes.application.port.in;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteDetails;
import org.springframework.modulith.NamedInterface;

import java.util.Optional;
import java.util.UUID;

/**
 * Looks one note up by id alone, across owners. Part of the notes module's {@code api} named
 * interface: it is for other modules reacting to a notes event ("note X changed - what does it
 * look like now?"), not for end-user requests, which must always go through an owner-scoped use
 * case. Empty when the note no longer exists, e.g. it was deleted after the event was published.
 */
@NamedInterface( "api" )
public interface LoadNoteDetailsUseCase {

    Optional<NoteDetails> execute( LoadNoteDetailsCommand command );

    record LoadNoteDetailsCommand( UUID id ) {}

}
