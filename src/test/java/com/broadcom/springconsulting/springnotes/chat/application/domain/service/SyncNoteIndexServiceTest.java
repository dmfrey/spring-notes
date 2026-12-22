package com.broadcom.springconsulting.springnotes.chat.application.domain.service;

import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase.SyncNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.IndexNotePort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadNoteSourcePort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadNoteSourcePort.NoteSource;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.RemoveNoteIndexPort;
import com.github.f4b6a3.uuid.UuidCreator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith( MockitoExtension.class )
class SyncNoteIndexServiceTest {

    static final String TEST_OWNER = "test-user-sub";

    @Mock
    LoadNoteSourcePort loadNoteSourcePort;

    @Mock
    IndexNotePort indexNotePort;

    @Mock
    RemoveNoteIndexPort removeNoteIndexPort;

    SyncNoteIndexService service;

    @BeforeEach
    void setUp() {
        service = new SyncNoteIndexService( loadNoteSourcePort, indexNotePort, removeNoteIndexPort, new NoteIndexLocks() );
    }

    @Test
    void execute_whenTheNoteExists_indexesItsCurrentState() {

        var id = UuidCreator.getTimeOrderedEpoch();
        when( loadNoteSourcePort.loadNote( id ) ).thenReturn( Optional.of( new NoteSource( id, TEST_OWNER, "Title", "Current content" ) ) );

        service.execute( new SyncNoteIndexCommand( id ) );

        verify( indexNotePort ).index( id, TEST_OWNER, "Title", "Current content" );
        verifyNoInteractions( removeNoteIndexPort );

    }

    @Test
    void execute_whenTheNoteIsGone_dropsAnyStaleIndexEntry() {

        var id = UuidCreator.getTimeOrderedEpoch();
        when( loadNoteSourcePort.loadNote( id ) ).thenReturn( Optional.empty() );

        service.execute( new SyncNoteIndexCommand( id ) );

        verify( removeNoteIndexPort ).remove( id );
        verifyNoInteractions( indexNotePort );

    }

}
