package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ChecklistItem;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.Note;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteHistory;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.CreateNoteUseCase.CreateNoteCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.AppendNoteEventPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.SaveNotePort;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.assertj.core.groups.Tuple;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith( MockitoExtension.class )
class CreateNoteServiceTest {

    static final String TEST_OWNER = "test-user-sub";

    @Mock
    SaveNotePort saveNotePort;

    @Mock
    AppendNoteEventPort appendNoteEventPort;

    @Captor
    ArgumentCaptor<NoteCreated> eventCaptor;

    CreateNoteService service;

    @BeforeEach
    void setUp() {
        service = new CreateNoteService( saveNotePort, appendNoteEventPort, ObservationRegistry.NOOP );
    }

    @Test
    void execute_savesTheNoteAndAppendsItsEventUnderTheSameId() {

        var result = service.execute( new CreateNoteCommand( TEST_OWNER, "My Title", "Some content", null, null ) );

        assertThat( result ).isEqualTo( new Note( result.id(), "My Title", "Some content", NoteType.TEXT, List.of() ) );
        assertThat( result.id() ).isNotNull();

        verify( saveNotePort ).saveNote( result, TEST_OWNER );
        verify( appendNoteEventPort ).append( eventCaptor.capture(), eq( TEST_OWNER ), eq( NoteHistory.NEW_NOTE ) );
        assertThat( eventCaptor.getValue().owner() ).isEqualTo( TEST_OWNER );
        assertThat( Note.from( eventCaptor.getValue() ) ).isEqualTo( result );

    }

    @Test
    void execute_withListType_assignsIdsToItems() {

        var result = service.execute( new CreateNoteCommand( TEST_OWNER, "Groceries", null, NoteType.LIST, List.of( "Milk", "Eggs" ) ) );

        assertThat( result.items() )
                .extracting( ChecklistItem::text, ChecklistItem::checked )
                .containsExactly( Tuple.tuple( "Milk", false ), Tuple.tuple( "Eggs", false ) );
        assertThat( result.items() ).extracting( ChecklistItem::id ).doesNotContainNull().doesNotHaveDuplicates();

    }

    @Test
    void execute_whenTheNoteIsRefused_storesNothing() {

        assertThatThrownBy( () -> service.execute( new CreateNoteCommand( TEST_OWNER, "  ", "Some content", NoteType.TEXT, null ) ) )
                .isInstanceOf( IllegalArgumentException.class );

        verifyNoInteractions( saveNotePort, appendNoteEventPort );

    }

}
