package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ChecklistAction;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ChecklistItem;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ConcurrentNoteChangeException;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteHistory;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteNotFoundException;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.ChecklistUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.AddChecklistItemUseCase.AddChecklistItemCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.AppendNoteEventPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteEventsPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.UpdateNoteItemsProjectionPort;
import com.github.f4b6a3.uuid.UuidCreator;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith( MockitoExtension.class )
class AddChecklistItemServiceTest {

    static final String TEST_OWNER = "test-user-sub";

    @Mock
    LoadNoteEventsPort loadNoteEventsPort;

    @Mock
    AppendNoteEventPort appendNoteEventPort;

    @Mock
    UpdateNoteItemsProjectionPort updateNoteItemsProjectionPort;

    @Captor
    ArgumentCaptor<ChecklistUpdated> eventCaptor;

    AddChecklistItemService service;

    @BeforeEach
    void setUp() {
        service = new AddChecklistItemService( loadNoteEventsPort, appendNoteEventPort, updateNoteItemsProjectionPort, new NoteChangeRetrier( TransactionOperations.withoutTransaction() ) );
    }

    @Test
    void execute_appendsItemAddedEventAndReturnsUpdatedNote() {

        var id = UuidCreator.getTimeOrderedEpoch();
        when( loadNoteEventsPort.loadEvents( id, TEST_OWNER ) )
                .thenReturn( listNoteEvents( id ) );

        var result = service.execute( new AddChecklistItemCommand( id, TEST_OWNER, "Milk" ) );

        assertThat( result.items() ).extracting( ChecklistItem::text ).containsExactly( "Milk" );

        verify( appendNoteEventPort ).append( eventCaptor.capture(), eq( TEST_OWNER ), eq( 1L ) );
        assertThat( eventCaptor.getValue().action() ).isEqualTo( ChecklistAction.ITEM_ADDED );
        assertThat( eventCaptor.getValue().text() ).isEqualTo( "Milk" );

        verify( updateNoteItemsProjectionPort ).updateItems( id, result.items(), TEST_OWNER, eventCaptor.getValue().occurredAt() );

    }

    @Test
    void execute_whenNoteNotOwnedOrMissing_throwsNoteNotFoundExceptionAndDoesNotAppendEvent() {

        var id = UuidCreator.getTimeOrderedEpoch();
        when( loadNoteEventsPort.loadEvents( id, TEST_OWNER ) ).thenReturn( new NoteHistory( NoteHistory.NEW_NOTE, List.of() ) );

        assertThatThrownBy( () -> service.execute( new AddChecklistItemCommand( id, TEST_OWNER, "Milk" ) ) )
                .isInstanceOf( NoteNotFoundException.class );

        verify( appendNoteEventPort, never() ).append( any(), any(), anyLong() );

    }

    @Test
    void execute_whenTheNoteChangedMeanwhile_decidesAgainOnTheNewerHistory() {

        var id = UuidCreator.getTimeOrderedEpoch();
        var stale = listNoteEvents( id );
        var current = new NoteHistory( 2, List.of(
                stale.events().getFirst(),
                new ChecklistUpdated( id, ChecklistAction.ITEM_ADDED, UuidCreator.getTimeOrderedEpoch(), "Eggs", null, null, Instant.now() ) ) );
        when( loadNoteEventsPort.loadEvents( id, TEST_OWNER ) ).thenReturn( stale ).thenReturn( current );

        doThrow( new ConcurrentNoteChangeException( id, stale.version(), null ) )
                .when( appendNoteEventPort ).append( any(), eq( TEST_OWNER ), eq( stale.version() ) );

        var result = service.execute( new AddChecklistItemCommand( id, TEST_OWNER, "Milk" ) );

        assertThat( result.items() ).extracting( ChecklistItem::text ).containsExactly( "Eggs", "Milk" );
        verify( appendNoteEventPort ).append( any(), eq( TEST_OWNER ), eq( current.version() ) );

    }

    private static NoteHistory listNoteEvents( UUID id ) {
        return new NoteHistory( 1, List.of( new NoteCreated( id, TEST_OWNER, "Groceries", null, NoteType.LIST, List.of(), Instant.now() ) ) );
    }

}
