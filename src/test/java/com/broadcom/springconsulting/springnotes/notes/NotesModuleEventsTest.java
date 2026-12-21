package com.broadcom.springconsulting.springnotes.notes;

import com.broadcom.springconsulting.springnotes.ModuleTestcontainersConfiguration;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.ChecklistUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteDeleted;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.AddChecklistItemUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.AddChecklistItemUseCase.AddChecklistItemCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.CreateNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.CreateNoteUseCase.CreateNoteCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.DeleteNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.DeleteNoteUseCase.DeleteNoteCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadAllNoteDetailsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadAllNoteDetailsUseCase.LoadAllNoteDetailsCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNoteDetailsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNoteDetailsUseCase.LoadNoteDetailsCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.UpdateNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.UpdateNoteUseCase.UpdateNoteCommand;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.modulith.test.PublishedEvents;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// The notes module on its own - no chat, no root configuration - checking the two things other
// modules rely on it for: the events it publishes (the "events" named interface) and the read use
// cases it exposes (the "api" one). What a consumer does with them is the consumer's test; this
// is the contract from the producer's side.
// extraIncludes: the REST adapters of both modules declare API versions, which only the root
// configuration module's WebConfiguration knows how to resolve - a standalone module context
// without it cannot even build its request mappings. The same module also brings @EnableAsync,
// the failed-publication resubmitter and security, so a JwtDecoder is mocked as in the full tests.
@ApplicationModuleTest( extraIncludes = "configuration" )
@Import( ModuleTestcontainersConfiguration.class )
class NotesModuleEventsTest {

    @MockitoBean
    JwtDecoder jwtDecoder;

    static final String OWNER = "user-sub-1";

    @Autowired
    CreateNoteUseCase createNoteUseCase;

    @Autowired
    UpdateNoteUseCase updateNoteUseCase;

    @Autowired
    AddChecklistItemUseCase addChecklistItemUseCase;

    @Autowired
    DeleteNoteUseCase deleteNoteUseCase;

    @Autowired
    LoadNoteDetailsUseCase loadNoteDetailsUseCase;

    @Autowired
    LoadAllNoteDetailsUseCase loadAllNoteDetailsUseCase;

    @Test
    void creatingANotePublishesNoteCreated( PublishedEvents events ) {

        var note = createNoteUseCase.execute( new CreateNoteCommand( OWNER, "Title", "Content", NoteType.TEXT, List.of() ) );

        assertThat( events.ofType( NoteCreated.class ).matchingValue( NoteCreated::noteId, note.id() ) )
                .singleElement()
                .satisfies( event -> {
                    assertThat( event.owner() ).isEqualTo( OWNER );
                    assertThat( event.title() ).isEqualTo( "Title" );
                } );

    }

    @Test
    void updatingANotePublishesNoteUpdated( PublishedEvents events ) {

        var note = createNoteUseCase.execute( new CreateNoteCommand( OWNER, "Title", "Content", NoteType.TEXT, List.of() ) );

        updateNoteUseCase.execute( new UpdateNoteCommand( note.id(), OWNER, "New Title", "New content" ) );

        assertThat( events.ofType( NoteUpdated.class ).matchingValue( NoteUpdated::noteId, note.id() ) ).hasSize( 1 );

    }

    @Test
    void changingAChecklistPublishesChecklistUpdated( PublishedEvents events ) {

        var note = createNoteUseCase.execute( new CreateNoteCommand( OWNER, "Groceries", null, NoteType.LIST, List.of( "Milk" ) ) );

        addChecklistItemUseCase.execute( new AddChecklistItemCommand( note.id(), OWNER, "Bread" ) );

        assertThat( events.ofType( ChecklistUpdated.class ).matchingValue( ChecklistUpdated::noteId, note.id() ) ).hasSize( 1 );

    }

    @Test
    void deletingANotePublishesNoteDeleted( PublishedEvents events ) {

        var note = createNoteUseCase.execute( new CreateNoteCommand( OWNER, "Title", "Content", NoteType.TEXT, List.of() ) );

        deleteNoteUseCase.execute( new DeleteNoteCommand( note.id(), OWNER ) );

        assertThat( events.ofType( NoteDeleted.class ).matchingValue( NoteDeleted::noteId, note.id() ) ).hasSize( 1 );

    }

    @Test
    void theReadApiShowsTheNoteAsItIsNow() {

        var note = createNoteUseCase.execute( new CreateNoteCommand( OWNER, "Title", "Content", NoteType.TEXT, List.of() ) );
        updateNoteUseCase.execute( new UpdateNoteCommand( note.id(), OWNER, "New Title", "New content" ) );

        var details = loadNoteDetailsUseCase.execute( new LoadNoteDetailsCommand( note.id() ) );

        assertThat( details ).hasValueSatisfying( d -> {
            assertThat( d.owner() ).isEqualTo( OWNER );
            assertThat( d.title() ).isEqualTo( "New Title" );
            assertThat( d.content() ).isEqualTo( "New content" );
        } );

    }

    @Test
    void theReadApiPagesThroughNotesOfEveryOwner() {

        var mine = createNoteUseCase.execute( new CreateNoteCommand( OWNER, "Mine", "a", NoteType.TEXT, List.of() ) );
        var theirs = createNoteUseCase.execute( new CreateNoteCommand( "user-sub-2", "Theirs", "b", NoteType.TEXT, List.of() ) );

        var all = loadAllNoteDetailsUseCase.execute( new LoadAllNoteDetailsCommand( null, 1000 ) );

        assertThat( all ).extracting( d -> d.id() ).contains( mine.id(), theirs.id() );

    }

}
