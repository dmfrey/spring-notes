package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteDetails;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadAllNoteDetailsUseCase.LoadAllNoteDetailsCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteDetailsPort;
import com.github.f4b6a3.uuid.UuidCreator;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith( MockitoExtension.class )
class LoadAllNoteDetailsServiceTest {

    @Mock
    LoadNoteDetailsPort loadNoteDetailsPort;

    LoadAllNoteDetailsService service;

    @BeforeEach
    void setUp() {
        service = new LoadAllNoteDetailsService( loadNoteDetailsPort, ObservationRegistry.NOOP );
    }

    @Test
    void execute_delegatesToPort() {

        var after = UuidCreator.getTimeOrderedEpoch();
        var page = List.of( new NoteDetails( UuidCreator.getTimeOrderedEpoch(), "owner", "Title", "Content", NoteType.TEXT, List.of() ) );
        when( loadNoteDetailsPort.loadAll( after, 10 ) ).thenReturn( page );

        var result = service.execute( new LoadAllNoteDetailsCommand( after, 10 ) );

        assertThat( result ).isEqualTo( page );
        verify( loadNoteDetailsPort ).loadAll( after, 10 );

    }

    @Test
    void command_withNonPositiveLimit_usesTheDefault() {

        assertThat( new LoadAllNoteDetailsCommand( null, 0 ).limit() ).isEqualTo( LoadAllNoteDetailsCommand.DEFAULT_LIMIT );

    }

}
