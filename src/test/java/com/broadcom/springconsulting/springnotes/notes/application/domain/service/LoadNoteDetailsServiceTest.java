package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteDetails;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNoteDetailsUseCase.LoadNoteDetailsCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteDetailsPort;
import com.github.f4b6a3.uuid.UuidCreator;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith( MockitoExtension.class )
class LoadNoteDetailsServiceTest {

    @Mock
    LoadNoteDetailsPort loadNoteDetailsPort;

    LoadNoteDetailsService service;

    @BeforeEach
    void setUp() {
        service = new LoadNoteDetailsService( loadNoteDetailsPort, ObservationRegistry.NOOP );
    }

    @Test
    void execute_delegatesToPort() {

        var id = UuidCreator.getTimeOrderedEpoch();
        var details = new NoteDetails( id, "owner", "Title", "Content", NoteType.TEXT, List.of() );
        when( loadNoteDetailsPort.loadById( id ) ).thenReturn( Optional.of( details ) );

        var result = service.execute( new LoadNoteDetailsCommand( id ) );

        assertThat( result ).contains( details );
        verify( loadNoteDetailsPort ).loadById( id );

    }

    @Test
    void execute_whenTheNoteDoesNotExist_isEmpty() {

        var id = UuidCreator.getTimeOrderedEpoch();
        when( loadNoteDetailsPort.loadById( id ) ).thenReturn( Optional.empty() );

        assertThat( service.execute( new LoadNoteDetailsCommand( id ) ) ).isEmpty();

    }

}
