package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ChecklistAction;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.Note;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteNotFoundException;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.ChecklistUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.AddChecklistItemUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.AppendNoteEventPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteEventsPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.UpdateNoteItemsProjectionPort;
import com.github.f4b6a3.uuid.UuidCreator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
class AddChecklistItemService implements AddChecklistItemUseCase {

    private static final Logger log = LoggerFactory.getLogger( AddChecklistItemService.class );

    private final LoadNoteEventsPort loadNoteEventsPort;
    private final AppendNoteEventPort appendNoteEventPort;
    private final UpdateNoteItemsProjectionPort updateNoteItemsProjectionPort;
    private final NoteChangeRetrier noteChangeRetrier;

    AddChecklistItemService( LoadNoteEventsPort loadNoteEventsPort, AppendNoteEventPort appendNoteEventPort, UpdateNoteItemsProjectionPort updateNoteItemsProjectionPort, NoteChangeRetrier noteChangeRetrier ) {
        this.loadNoteEventsPort = loadNoteEventsPort;
        this.appendNoteEventPort = appendNoteEventPort;
        this.updateNoteItemsProjectionPort = updateNoteItemsProjectionPort;
        this.noteChangeRetrier = noteChangeRetrier;
    }

    @Override
    public Note execute( AddChecklistItemCommand command ) {
        log.debug( "Adding checklist item to note {}", command.id() );

        return noteChangeRetrier.execute( () -> {
            // Ownership is enforced entirely by loadEvents' own WHERE aggregate_id = :id AND
            // owner = :owner - an empty result means "not found or not yours", and the two
            // cases are deliberately indistinguishable to the caller (NoteNotFoundException).
            var history = loadNoteEventsPort.loadEvents( command.id(), command.owner() );
            history.note().orElseThrow( () -> new NoteNotFoundException( command.id() ) );

            var event = new ChecklistUpdated(
                    command.id(), ChecklistAction.ITEM_ADDED,
                    UuidCreator.getTimeOrderedEpoch(), command.text(), null, null,
                    Instant.now()
            );

            appendNoteEventPort.append( event, command.owner(), history.version() );

            var updated = history.append( event ).note()
                    .orElseThrow( () -> new NoteNotFoundException( command.id() ) );

            updateNoteItemsProjectionPort.updateItems( command.id(), updated.items(), command.owner(), event.occurredAt() );

            return updated;
        } );
    }

}
