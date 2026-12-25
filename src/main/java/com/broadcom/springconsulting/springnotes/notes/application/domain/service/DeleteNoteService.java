package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteNotFoundException;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteDeleted;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.DeleteNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.AppendNoteEventPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.DeleteNotePort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteEventsPort;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
class DeleteNoteService implements DeleteNoteUseCase {

    private static final Logger log = LoggerFactory.getLogger( DeleteNoteService.class );

    private final LoadNoteEventsPort loadNoteEventsPort;
    private final DeleteNotePort deleteNotePort;
    private final AppendNoteEventPort appendNoteEventPort;
    private final ObservationRegistry observationRegistry;
    private final NoteChangeRetrier noteChangeRetrier;

    DeleteNoteService(
            LoadNoteEventsPort loadNoteEventsPort,
            DeleteNotePort deleteNotePort,
            AppendNoteEventPort appendNoteEventPort,
            ObservationRegistry observationRegistry,
            NoteChangeRetrier noteChangeRetrier
    ) {
        this.loadNoteEventsPort = loadNoteEventsPort;
        this.deleteNotePort = deleteNotePort;
        this.appendNoteEventPort = appendNoteEventPort;
        this.observationRegistry = observationRegistry;
        this.noteChangeRetrier = noteChangeRetrier;
    }

    @Override
    public void execute( DeleteNoteCommand command ) {
        log.debug( "Deleting note {}", command.id() );

        Observation.createNotStarted( "notes.delete", observationRegistry )
                .observe( () -> noteChangeRetrier.execute( () -> {
                    var history = loadNoteEventsPort.loadEvents( command.id(), command.owner() );
                    history.note().orElseThrow( () -> new NoteNotFoundException( command.id() ) );

                    appendNoteEventPort.append( new NoteDeleted( command.id(), Instant.now() ), command.owner(), history.version() );

                    return deleteNotePort.deleteNote( command.id(), command.owner() );
                } ) );
    }

}
