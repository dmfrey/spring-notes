package com.broadcom.springconsulting.springnotes.chat.adapter.in.event;

import com.broadcom.springconsulting.springnotes.chat.application.port.in.RemoveNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.RemoveNoteIndexUseCase.RemoveNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase.SyncNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.ChecklistUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteDeleted;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteEvent;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteUpdated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Chat's end of the notes -> chat seam. The notes module publishes every NoteEvent in-process
// from its event store, inside the transaction that wrote it; Spring Modulith records that
// publication durably in event_publication and delivers it here only after the commit, on its own
// thread (@ApplicationModuleListener = @Async + @Transactional + @TransactionalEventListener).
// A failure leaves the publication incomplete, to be resubmitted by
// EventPublicationConfiguration - at-least-once, like the RabbitMQ consumer this replaced.
//
// Events are treated as notifications, not as data: nothing here reads a payload except the id.
// The use cases re-read the note's current state, so delivery order doesn't matter (delivery is
// asynchronous, and a retried event can overtake a later one) and the index converges on the
// truth no matter how many times an event is replayed.
@Component
class NoteIndexEventListener {

    private static final Logger log = LoggerFactory.getLogger( NoteIndexEventListener.class );

    private final SyncNoteIndexUseCase syncNoteIndexUseCase;
    private final RemoveNoteIndexUseCase removeNoteIndexUseCase;

    NoteIndexEventListener( SyncNoteIndexUseCase syncNoteIndexUseCase, RemoveNoteIndexUseCase removeNoteIndexUseCase ) {
        this.syncNoteIndexUseCase = syncNoteIndexUseCase;
        this.removeNoteIndexUseCase = removeNoteIndexUseCase;
    }

    // One method for the whole sealed NoteEvent family on purpose: the exhaustive switch makes a
    // new event type a compile error here instead of a silently un-indexed change.
    //
    // NOT_SUPPORTED overrides the REQUIRES_NEW that @ApplicationModuleListener brings. The use
    // cases serialise each note's read-then-write with NoteIndexLocks, and that only works if the
    // write has *committed* when the lock is released - inside a transaction opened here, it would
    // commit after the lock was gone and a concurrent delete could miss the uncommitted row. It also
    // keeps a database connection from being held while waiting for a lock or for the embedding
    // model. The index write is a single idempotent upsert, so it needs no transaction of its own.
    @Transactional( propagation = Propagation.NOT_SUPPORTED )
    @ApplicationModuleListener
    void on( NoteEvent event ) {
        log.debug( "Handling {} for note {}", event.getClass().getSimpleName(), event.noteId() );

        switch ( event ) {
            case NoteCreated created -> syncNoteIndexUseCase.execute( new SyncNoteIndexCommand( created.noteId() ) );
            case NoteUpdated updated -> syncNoteIndexUseCase.execute( new SyncNoteIndexCommand( updated.noteId() ) );
            case ChecklistUpdated checklistUpdated -> syncNoteIndexUseCase.execute( new SyncNoteIndexCommand( checklistUpdated.noteId() ) );
            case NoteDeleted deleted -> removeNoteIndexUseCase.execute( new RemoveNoteIndexCommand( deleted.noteId() ) );
        }
    }

}
