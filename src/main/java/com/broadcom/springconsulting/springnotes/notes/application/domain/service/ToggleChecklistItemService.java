package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.Note;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteNotFoundException;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.ToggleChecklistItemUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.AppendNoteEventPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteEventsPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.UpdateNoteItemsProjectionPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
class ToggleChecklistItemService implements ToggleChecklistItemUseCase {

    private static final Logger log = LoggerFactory.getLogger( ToggleChecklistItemService.class );

    private final LoadNoteEventsPort loadNoteEventsPort;
    private final AppendNoteEventPort appendNoteEventPort;
    private final UpdateNoteItemsProjectionPort updateNoteItemsProjectionPort;
    private final NoteChangeRetrier noteChangeRetrier;

    ToggleChecklistItemService( LoadNoteEventsPort loadNoteEventsPort, AppendNoteEventPort appendNoteEventPort, UpdateNoteItemsProjectionPort updateNoteItemsProjectionPort, NoteChangeRetrier noteChangeRetrier ) {
        this.loadNoteEventsPort = loadNoteEventsPort;
        this.appendNoteEventPort = appendNoteEventPort;
        this.updateNoteItemsProjectionPort = updateNoteItemsProjectionPort;
        this.noteChangeRetrier = noteChangeRetrier;
    }

    @Override
    public Note execute( ToggleChecklistItemCommand command ) {
        log.debug( "Toggling checklist item {} on note {} to checked={}", command.itemId(), command.id(), command.checked() );

        return noteChangeRetrier.execute( () -> {
            var history = loadNoteEventsPort.loadEvents( command.id(), command.owner() );
            var note = history.note().orElseThrow( () -> new NoteNotFoundException( command.id() ) );

            var event = note.setItemChecked( command.itemId(), command.checked(), Instant.now() );
            appendNoteEventPort.append( event, command.owner(), history.version() );

            var updated = note.apply( event );
            updateNoteItemsProjectionPort.updateItems( command.id(), updated.items(), command.owner(), event.occurredAt() );

            return updated;
        } );
    }

}
