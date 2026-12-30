package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.Note;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteHistory;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteNotFoundException;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.UpdateNoteUseCase.UpdateNoteCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.AppendNoteEventPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteEventsPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.UpdateNoteProjectionPort;
import com.github.f4b6a3.uuid.UuidCreator;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith( MockitoExtension.class )
class UpdateNoteServiceTest {

    static final String TEST_OWNER = "test-user-sub";

    @Mock
    LoadNoteEventsPort loadNoteEventsPort;

    @Mock
    AppendNoteEventPort appendNoteEventPort;

    @Mock
    UpdateNoteProjectionPort updateNoteProjectionPort;

    @Captor
    ArgumentCaptor<NoteUpdated> eventCaptor;

    UpdateNoteService service;

    @BeforeEach
    void setUp() {
        service = new UpdateNoteService( loadNoteEventsPort, appendNoteEventPort, updateNoteProjectionPort, ObservationRegistry.NOOP, new NoteChangeRetrier( TransactionOperations.withoutTransaction() ) );
    }

    @Test
    void execute_appendsNoteUpdatedEventAndReturnsUpdatedNote() {

        var id = UuidCreator.getTimeOrderedEpoch();
        when( loadNoteEventsPort.loadEvents( id, TEST_OWNER ) ).thenReturn( existingEventFor( id ) );

        var result = service.execute( new UpdateNoteCommand( id, TEST_OWNER, "New Title", "New content" ) );

        assertThat( result ).isEqualTo( new Note( id, "New Title", "New content", NoteType.TEXT, List.of() ) );

        verify( appendNoteEventPort ).append( eventCaptor.capture(), eq( TEST_OWNER ), eq( 1L ) );
        assertThat( eventCaptor.getValue().noteId() ).isEqualTo( id );
        assertThat( eventCaptor.getValue().title() ).isEqualTo( "New Title" );
        assertThat( eventCaptor.getValue().content() ).isEqualTo( "New content" );

    }

    @Test
    void execute_updatesTheReadTableWithTheStoredEvent() {

        var id = UuidCreator.getTimeOrderedEpoch();
        when( loadNoteEventsPort.loadEvents( id, TEST_OWNER ) ).thenReturn( existingEventFor( id ) );

        service.execute( new UpdateNoteCommand( id, TEST_OWNER, "New Title", "New content" ) );

        verify( appendNoteEventPort ).append( eventCaptor.capture(), eq( TEST_OWNER ), eq( 1L ) );
        verify( updateNoteProjectionPort ).updateProjection( id, "New Title", "New content", TEST_OWNER, eventCaptor.getValue().occurredAt() );

    }

    @Test
    void execute_whenTheEditIsRefused_storesNothing() {

        var id = UuidCreator.getTimeOrderedEpoch();
        when( loadNoteEventsPort.loadEvents( id, TEST_OWNER ) ).thenReturn( existingEventFor( id ) );

        assertThatThrownBy( () -> service.execute( new UpdateNoteCommand( id, TEST_OWNER, "  ", "New content" ) ) )
                .isInstanceOf( IllegalArgumentException.class );

        verifyNoInteractions( appendNoteEventPort, updateNoteProjectionPort );

    }

    @Test
    void execute_whenNoteNotOwnedOrMissing_throwsNoteNotFoundExceptionAndDoesNotAppendEvent() {

        var id = UuidCreator.getTimeOrderedEpoch();
        when( loadNoteEventsPort.loadEvents( id, TEST_OWNER ) ).thenReturn( new NoteHistory( NoteHistory.NEW_NOTE, List.of() ) );

        assertThatThrownBy( () -> service.execute( new UpdateNoteCommand( id, TEST_OWNER, "New Title", "New content" ) ) )
                .isInstanceOf( NoteNotFoundException.class );

        verify( appendNoteEventPort, never() ).append( any(), any(), anyLong() );

    }

    private static NoteHistory existingEventFor( UUID id ) {
        return new NoteHistory( 1, List.of( new NoteCreated( id, TEST_OWNER, "Existing Title", "Existing content", NoteType.TEXT, List.of(), Instant.now() ) ) );
    }

}
