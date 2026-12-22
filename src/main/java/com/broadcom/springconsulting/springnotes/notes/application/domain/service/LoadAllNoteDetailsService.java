package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteDetails;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadAllNoteDetailsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteDetailsPort;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
class LoadAllNoteDetailsService implements LoadAllNoteDetailsUseCase {

    private static final Logger log = LoggerFactory.getLogger( LoadAllNoteDetailsService.class );

    private final LoadNoteDetailsPort loadNoteDetailsPort;
    private final ObservationRegistry observationRegistry;

    LoadAllNoteDetailsService( LoadNoteDetailsPort loadNoteDetailsPort, ObservationRegistry observationRegistry ) {
        this.loadNoteDetailsPort = loadNoteDetailsPort;
        this.observationRegistry = observationRegistry;
    }

    @Override
    public List<NoteDetails> execute( LoadAllNoteDetailsCommand command ) {
        log.debug( "Loading all note details after {} with limit {}", command.after(), command.limit() );

        return Observation.createNotStarted( "notes.details.all", observationRegistry )
                .observe( () -> loadNoteDetailsPort.loadAll( command.after(), command.limit() ) );
    }

}
