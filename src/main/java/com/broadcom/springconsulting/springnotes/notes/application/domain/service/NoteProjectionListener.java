package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.UpdateNoteProjectionPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// Keeps the notes read projection in sync with events already durably appended by the write
// side. Only handles NoteUpdated for now - NoteCreated/NoteDeleted still write the projection
// directly from CreateNoteService/DeleteNoteService until they're cut over too.
@Component
class NoteProjectionListener {

    private static final Logger log = LoggerFactory.getLogger( NoteProjectionListener.class );

    private final UpdateNoteProjectionPort updateNoteProjectionPort;

    NoteProjectionListener( UpdateNoteProjectionPort updateNoteProjectionPort ) {
        this.updateNoteProjectionPort = updateNoteProjectionPort;
    }

    // Ordered ahead of every other after-commit listener on purpose. Other modules (chat) are told
    // about a NoteUpdated in the same commit, asynchronously, and respond by re-reading the note
    // through notes' api - which reads this projection. After-commit callbacks run in @Order
    // sequence on the committing thread, so with this first the projection is written before the
    // other module's listener is even handed to its executor; without it the two race, and chat
    // can index the note's previous title and content. If this projection ever moves to a
    // different thread or to a later phase, NoteUpdated must stop being published to other
    // modules until it has run.
    @Order( Ordered.HIGHEST_PRECEDENCE )
    @TransactionalEventListener( phase = TransactionPhase.AFTER_COMMIT )
    void onNoteEventPublished( NoteEventPublished published ) {
        if ( published.event() instanceof NoteUpdated updated ) {
            log.debug( "Updating projection for note {}", updated.noteId() );

            updateNoteProjectionPort.updateProjection(
                    updated.noteId(), updated.title(), updated.content(), published.owner(), updated.occurredAt()
            );
        }
    }

}
