package com.broadcom.springconsulting.springnotes.notes.adapter.out.persistence;

import com.broadcom.springconsulting.springnotes.DataTestcontainersConfiguration;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ConcurrentNoteChangeException;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.Note;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteHistory;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteDeleted;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteUpdated;
import com.broadcom.springconsulting.springnotes.notes.configuration.NotesConfiguration;
import com.github.f4b6a3.uuid.UuidCreator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jdbc.test.autoconfigure.DataJdbcTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJdbcTest
@AutoConfigureTestDatabase( replace = AutoConfigureTestDatabase.Replace.NONE )
@Import( { NotesConfiguration.class, DataTestcontainersConfiguration.class } )
class NoteEventStoreAdapterTest {

    static final String OWNER = "user-sub-1";
    static final String OTHER_OWNER = "user-sub-2";

    @Autowired
    DataSource dataSource;

    NoteEventStoreAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new NoteEventStoreAdapter( new NamedParameterJdbcTemplate( dataSource ), JsonMapper.builder().build() );
    }

    @Test
    void loadEvents_withNoEvents_returnsEmptyList() {

        var events = adapter.loadEvents( UuidCreator.getTimeOrderedEpoch(), OWNER ).events();

        assertThat( events ).isEmpty();

    }

    @Test
    void append_thenLoadEvents_returnsAppendedEvent() {

        var id = UuidCreator.getTimeOrderedEpoch();
        var event = new NoteCreated( id, OWNER, "My Title", "Some content", NoteType.TEXT, List.of(), Instant.now() );

        adapter.append( event, OWNER, 0 );

        var events = adapter.loadEvents( id, OWNER ).events();

        assertThat( events ).containsExactly( event );

    }

    @Test
    void append_multipleEvents_returnsThemInSequenceOrder() {

        var id = UuidCreator.getTimeOrderedEpoch();
        var created = new NoteCreated( id, OWNER, "Title", "Content", NoteType.TEXT, List.of(), Instant.now() );
        var updated = new NoteUpdated( id, "New Title", "New content", Instant.now() );
        var deleted = new NoteDeleted( id, Instant.now() );

        adapter.append( created, OWNER, 0 );
        adapter.append( updated, OWNER, 1 );
        adapter.append( deleted, OWNER, 2 );

        var events = adapter.loadEvents( id, OWNER ).events();

        assertThat( events ).containsExactly( created, updated, deleted );

    }

    @Test
    void loadEvents_reportsTheVersionTheNextEventMustExpect() {

        var id = UuidCreator.getTimeOrderedEpoch();

        assertThat( adapter.loadEvents( id, OWNER ).version() ).isEqualTo( NoteHistory.NEW_NOTE );

        adapter.append( new NoteCreated( id, OWNER, "Title", "Content", NoteType.TEXT, List.of(), Instant.now() ), OWNER, 0 );
        adapter.append( new NoteUpdated( id, "New Title", "New content", Instant.now() ), OWNER, 1 );

        assertThat( adapter.loadEvents( id, OWNER ).version() ).isEqualTo( 2 );

    }

    @Test
    void append_basedOnAnOutdatedVersion_isRejected() {

        var id = UuidCreator.getTimeOrderedEpoch();
        adapter.append( new NoteCreated( id, OWNER, "Title", "Content", NoteType.TEXT, List.of(), Instant.now() ), OWNER, 0 );
        adapter.append( new NoteUpdated( id, "New Title", "New content", Instant.now() ), OWNER, 1 );

        assertThatThrownBy( () -> adapter.append( new NoteUpdated( id, "Stale", "Stale", Instant.now() ), OWNER, 1 ) )
                .isInstanceOf( ConcurrentNoteChangeException.class );

    }

    @Test
    void loadEvents_onlyReturnsEventsForRequestedAggregate() {

        var id1 = UuidCreator.getTimeOrderedEpoch();
        var id2 = UuidCreator.getTimeOrderedEpoch();
        var event1 = new NoteCreated( id1, OWNER, "Note 1", "Content 1", NoteType.TEXT, List.of(), Instant.now() );
        var event2 = new NoteCreated( id2, OWNER, "Note 2", "Content 2", NoteType.TEXT, List.of(), Instant.now() );

        adapter.append( event1, OWNER, 0 );
        adapter.append( event2, OWNER, 0 );

        var events = adapter.loadEvents( id1, OWNER ).events();

        assertThat( events ).containsExactly( event1 );

    }

    @Test
    void loadEvents_withMismatchedOwner_returnsEmptyList() {

        var id = UuidCreator.getTimeOrderedEpoch();
        adapter.append( new NoteCreated( id, OWNER, "Title", "Content", NoteType.TEXT, List.of(), Instant.now() ), OWNER, 0 );

        var events = adapter.loadEvents( id, OTHER_OWNER ).events();

        assertThat( events ).isEmpty();

    }

    @Test
    void hydrate_ofLoadedEvents_reconstructsCurrentState() {

        var id = UuidCreator.getTimeOrderedEpoch();

        adapter.append( new NoteCreated( id, OWNER, "Original Title", "Original content", NoteType.TEXT, List.of(), Instant.now() ), OWNER, 0 );
        adapter.append( new NoteUpdated( id, "Revised Title", "Revised content", Instant.now() ), OWNER, 1 );

        var note = adapter.loadEvents( id, OWNER ).note();

        assertThat( note ).contains( new Note( id, "Revised Title", "Revised content", NoteType.TEXT, List.of() ) );

    }

    @Test
    void hydrate_ofLoadedEventsAfterDeletion_isEmpty() {

        var id = UuidCreator.getTimeOrderedEpoch();

        adapter.append( new NoteCreated( id, OWNER, "Title", "Content", NoteType.TEXT, List.of(), Instant.now() ), OWNER, 0 );
        adapter.append( new NoteDeleted( id, Instant.now() ), OWNER, 1 );

        var note = adapter.loadEvents( id, OWNER ).note();

        assertThat( note ).isEmpty();

    }

    @Test
    void loadUnpublished_returnsAppendedEvent() {

        var id = UuidCreator.getTimeOrderedEpoch();
        var event = new NoteCreated( id, OWNER, "Title", "Content", NoteType.TEXT, List.of(), Instant.now() );
        adapter.append( event, OWNER, 0 );

        var unpublished = adapter.loadUnpublished( 10 );

        assertThat( unpublished ).hasSize( 1 );
        assertThat( unpublished.get( 0 ).event() ).isEqualTo( event );

    }

    @Test
    void loadUnpublished_respectsLimit() {

        for ( int i = 0; i < 5; i++ ) {
            adapter.append( new NoteCreated( UuidCreator.getTimeOrderedEpoch(), OWNER, "Title " + i, "Content " + i, NoteType.TEXT, List.of(), Instant.now() ), OWNER, 0 );
        }

        var unpublished = adapter.loadUnpublished( 3 );

        assertThat( unpublished ).hasSize( 3 );

    }

    @Test
    void markPublished_excludesEventFromSubsequentLoadUnpublished() {

        var id = UuidCreator.getTimeOrderedEpoch();
        adapter.append( new NoteCreated( id, OWNER, "Title", "Content", NoteType.TEXT, List.of(), Instant.now() ), OWNER, 0 );
        var eventId = adapter.loadUnpublished( 10 ).get( 0 ).eventId();

        adapter.markPublished( eventId );

        assertThat( adapter.loadUnpublished( 10 ) ).isEmpty();

    }

}
