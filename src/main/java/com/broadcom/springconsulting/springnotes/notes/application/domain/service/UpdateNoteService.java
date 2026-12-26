package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.Note;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteNotFoundException;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.UpdateNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.AppendNoteEventPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteEventsPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.UpdateNoteProjectionPort;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
class UpdateNoteService implements UpdateNoteUseCase {

    private static final Logger log = LoggerFactory.getLogger( UpdateNoteService.class );

    private final LoadNoteEventsPort loadNoteEventsPort;
    private final AppendNoteEventPort appendNoteEventPort;
    private final UpdateNoteProjectionPort updateNoteProjectionPort;
    private final ObservationRegistry observationRegistry;
    private final NoteChangeRetrier noteChangeRetrier;

    UpdateNoteService(
            LoadNoteEventsPort loadNoteEventsPort,
            AppendNoteEventPort appendNoteEventPort,
            UpdateNoteProjectionPort updateNoteProjectionPort,
            ObservationRegistry observationRegistry,
            NoteChangeRetrier noteChangeRetrier
    ) {
        this.loadNoteEventsPort = loadNoteEventsPort;
        this.appendNoteEventPort = appendNoteEventPort;
        this.updateNoteProjectionPort = updateNoteProjectionPort;
        this.observationRegistry = observationRegistry;
        this.noteChangeRetrier = noteChangeRetrier;
    }

    @Override
    public Note execute( UpdateNoteCommand command ) {
        log.debug( "Updating note {}", command.id() );

        return Observation.createNotStarted( "notes.update", observationRegistry )
                .observe( () -> noteChangeRetrier.execute( () -> {
                    var history = loadNoteEventsPort.loadEvents( command.id(), command.owner() );
                    var note = history.note().orElseThrow( () -> new NoteNotFoundException( command.id() ) );

                    var event = note.edit( command.title(), command.content(), Instant.now() );
                    appendNoteEventPort.append( event, command.owner(), history.version() );

                    // In the same transaction as the event, so that of two edits at once the one stored last
                    // is also the one the read table ends up with.
                    updateNoteProjectionPort.updateProjection( command.id(), event.title(), event.content(), command.owner(), event.occurredAt() );

                    return note.apply( event ).orElseThrow();
                } ) );
    }

}
