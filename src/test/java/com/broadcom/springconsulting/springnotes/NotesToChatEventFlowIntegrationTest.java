package com.broadcom.springconsulting.springnotes;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.AddChecklistItemUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.AddChecklistItemUseCase.AddChecklistItemCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.CreateNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.CreateNoteUseCase.CreateNoteCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.DeleteNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.DeleteNoteUseCase.DeleteNoteCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.UpdateNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.UpdateNoteUseCase.UpdateNoteCommand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// The whole notes -> chat seam through the real application context, driven only through notes'
// public use cases and observed only in chat's own table: a note written through the notes module
// must end up in (and stay in step with, and leave) the chat index, with no RabbitMQ consumer in
// between. Delivery is asynchronous - Spring Modulith runs the chat listener after the notes
// transaction commits - hence the polling. Needs the full TestcontainersConfiguration because
// indexing really embeds the note through Ollama.
@SpringBootTest
@Import( TestcontainersConfiguration.class )
class NotesToChatEventFlowIntegrationTest {

    static final String OWNER = "user-sub-1";
    static final Duration TIMEOUT = Duration.ofSeconds( 90 );

    @MockitoBean
    JwtDecoder jwtDecoder;

    @Autowired
    CreateNoteUseCase createNoteUseCase;

    @Autowired
    UpdateNoteUseCase updateNoteUseCase;

    @Autowired
    AddChecklistItemUseCase addChecklistItemUseCase;

    @Autowired
    DeleteNoteUseCase deleteNoteUseCase;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute( "DELETE FROM vector_store" );
    }

    @Test
    void aCreatedNoteIsIndexed() {

        var note = createNoteUseCase.execute( new CreateNoteCommand( OWNER, "Grocery List", "Milk, eggs, bread", NoteType.TEXT, List.of() ) );

        await().atMost( TIMEOUT ).untilAsserted( () -> assertThat( indexedText( note.id() ) ).contains( "Milk, eggs, bread" ) );

        assertThat( indexedOwner( note.id() ) ).isEqualTo( OWNER );

    }

    @Test
    void anUpdatedNoteIsReindexedWithItsNewContent() {

        var note = createNoteUseCase.execute( new CreateNoteCommand( OWNER, "Plan", "Original plan", NoteType.TEXT, List.of() ) );
        await().atMost( TIMEOUT ).untilAsserted( () -> assertThat( indexedText( note.id() ) ).contains( "Original plan" ) );

        updateNoteUseCase.execute( new UpdateNoteCommand( note.id(), OWNER, "Plan", "Revised plan" ) );

        await().atMost( TIMEOUT ).untilAsserted( () -> assertThat( indexedText( note.id() ) ).contains( "Revised plan" ) );

    }

    @Test
    void aChecklistChangeIsReindexedFromTheNotesCurrentItems() {

        var note = createNoteUseCase.execute( new CreateNoteCommand( OWNER, "Groceries", null, NoteType.LIST, List.of( "Milk" ) ) );
        await().atMost( TIMEOUT ).untilAsserted( () -> assertThat( indexedText( note.id() ) ).contains( "- [ ] Milk" ) );

        addChecklistItemUseCase.execute( new AddChecklistItemCommand( note.id(), OWNER, "Bread" ) );

        await().atMost( TIMEOUT ).untilAsserted( () -> assertThat( indexedText( note.id() ) ).contains( "- [ ] Milk" ).contains( "- [ ] Bread" ) );

    }

    @Test
    void aDeletedNoteLeavesTheIndex() {

        var note = createNoteUseCase.execute( new CreateNoteCommand( OWNER, "Temporary", "Throwaway", NoteType.TEXT, List.of() ) );
        await().atMost( TIMEOUT ).untilAsserted( () -> assertThat( indexedContent( note.id() ) ).isNotEmpty() );

        deleteNoteUseCase.execute( new DeleteNoteCommand( note.id(), OWNER ) );

        await().atMost( TIMEOUT ).untilAsserted( () -> assertThat( indexedContent( note.id() ) ).isEmpty() );

    }

    @Test
    void everyPublicationIsCompletedOnceTheListenerHasRun() {

        var note = createNoteUseCase.execute( new CreateNoteCommand( OWNER, "Tracked", "Registry check", NoteType.TEXT, List.of() ) );
        await().atMost( TIMEOUT ).untilAsserted( () -> assertThat( indexedContent( note.id() ) ).isNotEmpty() );

        await().atMost( TIMEOUT ).untilAsserted( () -> assertThat( jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM event_publication WHERE completion_date IS NULL AND serialized_event LIKE ?",
                Integer.class, "%" + note.id() + "%" ) ).isZero() );

    }

    // All of the note's index text as one string. A checklist is one row of several lines, so
    // asserting on the List<String> of rows would compare whole rows instead of finding the text.
    private String indexedText( UUID noteId ) {
        return String.join( "\n", indexedContent( noteId ) );
    }

    private List<String> indexedContent( UUID noteId ) {
        return jdbcTemplate.queryForList( "SELECT content FROM vector_store WHERE id = ?", String.class, noteId );
    }

    private String indexedOwner( UUID noteId ) {
        return jdbcTemplate.queryForObject( "SELECT metadata->>'owner' FROM vector_store WHERE id = ?", String.class, noteId );
    }

}
