package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.UpdateNoteProjectionPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    // BEFORE_COMMIT, not AFTER_COMMIT: the projection is written inside the transaction that
    // appended the event, so it commits atomically with it - as the create, delete and checklist
    // paths already do. That matters beyond tidiness: other modules (chat) are told about a
    // NoteUpdated right after this commit, asynchronously, and respond by re-reading the note
    // through notes' api, i.e. this projection. An after-commit write would still be inside the
    // finishing transaction on its connection and not yet visible to that other thread, so chat
    // could index the note's previous title and content. (The trade-off: a failing projection
    // write now rolls the update back instead of leaving the event store ahead of the read model.)
    @TransactionalEventListener( phase = TransactionPhase.BEFORE_COMMIT )
    void onNoteEventPublished( NoteEventPublished published ) {
        if ( published.event() instanceof NoteUpdated updated ) {
            log.debug( "Updating projection for note {}", updated.noteId() );

            updateNoteProjectionPort.updateProjection(
                    updated.noteId(), updated.title(), updated.content(), published.owner(), updated.occurredAt()
            );
        }
    }

}
