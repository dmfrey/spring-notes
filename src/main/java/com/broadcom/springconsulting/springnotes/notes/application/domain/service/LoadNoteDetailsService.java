package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteDetails;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNoteDetailsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteDetailsPort;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
class LoadNoteDetailsService implements LoadNoteDetailsUseCase {

    private static final Logger log = LoggerFactory.getLogger( LoadNoteDetailsService.class );

    private final LoadNoteDetailsPort loadNoteDetailsPort;
    private final ObservationRegistry observationRegistry;

    LoadNoteDetailsService( LoadNoteDetailsPort loadNoteDetailsPort, ObservationRegistry observationRegistry ) {
        this.loadNoteDetailsPort = loadNoteDetailsPort;
        this.observationRegistry = observationRegistry;
    }

    @Override
    public Optional<NoteDetails> execute( LoadNoteDetailsCommand command ) {
        log.debug( "Loading details for note {}", command.id() );

        return Observation.createNotStarted( "notes.details", observationRegistry )
                .observe( () -> loadNoteDetailsPort.loadById( command.id() ) );
    }

}
