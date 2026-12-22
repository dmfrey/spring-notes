package com.broadcom.springconsulting.springnotes.chat.adapter.out.messaging;

import com.broadcom.springconsulting.springnotes.chat.application.port.in.RemoveNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.RemoveNoteIndexUseCase.RemoveNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase.SyncNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.chat.configuration.ChatConfiguration;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.ChecklistUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteDeleted;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteEvent;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteUpdated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

// The app's first-ever RabbitMQ *consumer* (previously only a publisher existed). Deliberately
// bound to the existing notes.events exchange rather than any notes-package code knowing about
// chat - pure pub/sub, notes stays completely unaware this feature exists. Deserializes the
// raw body with the same hand-rolled ObjectMapper approach as NoteEventStoreAdapter, rather
// than a framework message converter, since NoteEvent's polymorphic payload needs the same
// @JsonTypeInfo-aware handling either way.
//
// An event is only a *notification* here: this listener takes the note id out of it and the use
// case re-reads the note's current state. It used to index the text carried by the event, which
// is only correct if events arrive once, in order. They don't have to: the outbox publisher is
// at-least-once, so a redelivered or late NoteCreated could overwrite the text of a newer
// NoteUpdated and leave chat answering from stale content until the next edit.
@Component
class NoteIndexEventListener {

    private static final Logger log = LoggerFactory.getLogger( NoteIndexEventListener.class );

    private final SyncNoteIndexUseCase syncNoteIndexUseCase;
    private final RemoveNoteIndexUseCase removeNoteIndexUseCase;
    private final ObjectMapper objectMapper;

    NoteIndexEventListener( SyncNoteIndexUseCase syncNoteIndexUseCase, RemoveNoteIndexUseCase removeNoteIndexUseCase, ObjectMapper objectMapper ) {
        this.syncNoteIndexUseCase = syncNoteIndexUseCase;
        this.removeNoteIndexUseCase = removeNoteIndexUseCase;
        this.objectMapper = objectMapper;
    }

    @RabbitListener( queues = ChatConfiguration.NOTE_INDEX_QUEUE )
    void onMessage( byte[] body ) {
        var event = objectMapper.readValue( body, NoteEvent.class );

        log.debug( "Syncing index after {} for note {}", event.getClass().getSimpleName(), event.noteId() );

        // The sealed switch is exhaustive: a new NoteEvent subtype is a compile error here instead
        // of a silently un-indexed change.
        switch ( event ) {
            case NoteCreated created -> syncNoteIndexUseCase.execute( new SyncNoteIndexCommand( created.noteId() ) );
            case NoteUpdated updated -> syncNoteIndexUseCase.execute( new SyncNoteIndexCommand( updated.noteId() ) );
            case ChecklistUpdated checklistUpdated -> syncNoteIndexUseCase.execute( new SyncNoteIndexCommand( checklistUpdated.noteId() ) );
            case NoteDeleted deleted -> removeNoteIndexUseCase.execute( new RemoveNoteIndexCommand( deleted.noteId() ) );
        }
    }

}
