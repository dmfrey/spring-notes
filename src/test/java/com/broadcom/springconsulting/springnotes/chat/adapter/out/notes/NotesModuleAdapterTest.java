package com.broadcom.springconsulting.springnotes.chat.adapter.out.notes;

import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadNoteSourcePort.NoteSource;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ChecklistItem;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteDetails;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadAllNoteDetailsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadAllNoteDetailsUseCase.LoadAllNoteDetailsCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNoteDetailsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNoteDetailsUseCase.LoadNoteDetailsCommand;
import com.github.f4b6a3.uuid.UuidCreator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith( MockitoExtension.class )
class NotesModuleAdapterTest {

    static final String TEST_OWNER = "test-user-sub";

    @Mock
    LoadNoteDetailsUseCase loadNoteDetailsUseCase;

    @Mock
    LoadAllNoteDetailsUseCase loadAllNoteDetailsUseCase;

    NotesModuleAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new NotesModuleAdapter( loadNoteDetailsUseCase, loadAllNoteDetailsUseCase );
    }

    @Test
    void loadNote_forATextNote_passesItsContentThrough() {

        var id = UuidCreator.getTimeOrderedEpoch();
        when( loadNoteDetailsUseCase.execute( new LoadNoteDetailsCommand( id ) ) )
                .thenReturn( Optional.of( new NoteDetails( id, TEST_OWNER, "Title", "Content", NoteType.TEXT, List.of() ) ) );

        var source = adapter.loadNote( id );

        assertThat( source ).contains( new NoteSource( id, TEST_OWNER, "Title", "Content" ) );

    }

    @Test
    void loadNote_forAListNote_rendersItemsAsChecklistText() {

        var id = UuidCreator.getTimeOrderedEpoch();
        var items = List.of(
                new ChecklistItem( UuidCreator.getTimeOrderedEpoch(), "Milk", false ),
                new ChecklistItem( UuidCreator.getTimeOrderedEpoch(), "Eggs", true )
        );
        when( loadNoteDetailsUseCase.execute( new LoadNoteDetailsCommand( id ) ) )
                .thenReturn( Optional.of( new NoteDetails( id, TEST_OWNER, "Groceries", null, NoteType.LIST, items ) ) );

        var source = adapter.loadNote( id );

        assertThat( source ).map( NoteSource::content ).contains( "- [ ] Milk\n- [x] Eggs" );

    }

    @Test
    void loadNote_whenTheNoteDoesNotExist_isEmpty() {

        var id = UuidCreator.getTimeOrderedEpoch();
        when( loadNoteDetailsUseCase.execute( new LoadNoteDetailsCommand( id ) ) ).thenReturn( Optional.empty() );

        assertThat( adapter.loadNote( id ) ).isEmpty();

    }

    @Test
    void loadNotes_translatesEachPageEntry() {

        var id = UuidCreator.getTimeOrderedEpoch();
        var after = UuidCreator.getTimeOrderedEpoch();
        when( loadAllNoteDetailsUseCase.execute( new LoadAllNoteDetailsCommand( after, 25 ) ) )
                .thenReturn( List.of( new NoteDetails( id, TEST_OWNER, "Title", "Content", NoteType.TEXT, List.of() ) ) );

        var sources = adapter.loadNotes( after, 25 );

        assertThat( sources ).containsExactly( new NoteSource( id, TEST_OWNER, "Title", "Content" ) );

    }

}
