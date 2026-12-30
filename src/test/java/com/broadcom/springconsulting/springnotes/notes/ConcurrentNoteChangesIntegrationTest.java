package com.broadcom.springconsulting.springnotes.notes;

import com.broadcom.springconsulting.springnotes.DataTestcontainersConfiguration;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ChecklistItem;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.Note;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteHistory;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.AddChecklistItemUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.AddChecklistItemUseCase.AddChecklistItemCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.CreateNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.CreateNoteUseCase.CreateNoteCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.ReorderChecklistItemsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.ReorderChecklistItemsUseCase.ReorderChecklistItemsCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.UpdateNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.UpdateNoteUseCase.UpdateNoteCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteDetailsPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteEventsPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.UpdateNoteProjectionPort;
import com.broadcom.springconsulting.springnotes.notes.configuration.NotesConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.data.jdbc.test.autoconfigure.DataJdbcTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

// Real Postgres and real transactions on purpose: a mocked port can simulate the conflict but not
// what Postgres does next, which is to refuse every further statement in that transaction.
@DataJdbcTest
@Transactional( propagation = Propagation.NOT_SUPPORTED )
@AutoConfigureTestDatabase( replace = AutoConfigureTestDatabase.Replace.NONE )
@Import( { NotesConfiguration.class, DataTestcontainersConfiguration.class, ConcurrentNoteChangesIntegrationTest.CollidingLoads.class } )
class ConcurrentNoteChangesIntegrationTest {

    static final String OWNER = "user-sub-1";

    @Autowired
    CreateNoteUseCase createNote;

    @Autowired
    UpdateNoteUseCase updateNote;

    @Autowired
    AddChecklistItemUseCase addItem;

    @Autowired
    ReorderChecklistItemsUseCase reorderItems;

    @Autowired
    CollidingLoadNoteEventsPort events;

    @Autowired
    HeldUpdateNoteProjectionPort projection;

    @Autowired
    LoadNoteDetailsPort loadNoteDetailsPort;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update( "DELETE FROM note_events WHERE owner = ?", OWNER );
        jdbcTemplate.update( "DELETE FROM notes WHERE owner = ?", OWNER );
    }

    @Test
    void twoItemsAddedAtOnce_bothSurvive() throws Exception {

        var note = groceries();

        var outcomes = collide(
                () -> addItem.execute( new AddChecklistItemCommand( note.id(), OWNER, "Bread" ) ),
                () -> addItem.execute( new AddChecklistItemCommand( note.id(), OWNER, "Butter" ) ) );

        assertThat( outcomes ).allSatisfy( outcome -> assertThat( outcome.state() ).isEqualTo( Future.State.SUCCESS ) );
        assertThat( replayed( note.id() ).items() ).extracting( ChecklistItem::text )
                .containsExactlyInAnyOrder( "Milk", "Eggs", "Bread", "Butter" );
        assertReadTableMatchesEvents( note.id() );

    }

    // Whichever wins, "Bread" must survive. If the add commits first the reorder is judged again,
    // no longer names every item, and is refused.
    @Test
    void itemAddedDuringAReorder_isNotDropped() throws Exception {

        var note = groceries();
        var reversed = note.items().reversed().stream().map( ChecklistItem::id ).toList();

        var outcomes = collide(
                () -> addItem.execute( new AddChecklistItemCommand( note.id(), OWNER, "Bread" ) ),
                () -> reorderItems.execute( new ReorderChecklistItemsCommand( note.id(), OWNER, reversed ) ) );

        assertThat( outcomes.getFirst().state() ).isEqualTo( Future.State.SUCCESS );
        if ( outcomes.getLast().state() == Future.State.FAILED ) {
            assertThat( outcomes.getLast().exceptionNow() ).isInstanceOf( IllegalArgumentException.class );
        }
        assertThat( replayed( note.id() ).items() ).extracting( ChecklistItem::text )
                .containsExactlyInAnyOrder( "Milk", "Eggs", "Bread" );
        assertReadTableMatchesEvents( note.id() );

    }

    @Test
    void renameAndAddedItemAtOnce_bothSurvive() throws Exception {

        var note = groceries();

        var outcomes = collide(
                () -> updateNote.execute( new UpdateNoteCommand( note.id(), OWNER, "Weekly shop", "For Saturday" ) ),
                () -> addItem.execute( new AddChecklistItemCommand( note.id(), OWNER, "Bread" ) ) );

        assertThat( outcomes ).allSatisfy( outcome -> assertThat( outcome.state() ).isEqualTo( Future.State.SUCCESS ) );
        assertThat( replayed( note.id() ).title() ).isEqualTo( "Weekly shop" );
        assertThat( replayed( note.id() ).items() ).extracting( ChecklistItem::text ).containsExactly( "Milk", "Eggs", "Bread" );
        assertReadTableMatchesEvents( note.id() );

    }

    // Holds back whichever edit reaches the read table first, giving the other every chance to get there
    // before it. The table must still end up with the edit that was stored last.
    @Test
    void twoEditsAtOnce_leaveTheReadTableOnTheLatest() throws Exception {

        var note = groceries();
        projection.holdNextUpdate();

        var outcomes = collide(
                () -> updateNote.execute( new UpdateNoteCommand( note.id(), OWNER, "Weekly shop", "For Saturday" ) ),
                () -> updateNote.execute( new UpdateNoteCommand( note.id(), OWNER, "Party shop", "For Sunday" ) ) );

        assertThat( outcomes ).allSatisfy( outcome -> assertThat( outcome.state() ).isEqualTo( Future.State.SUCCESS ) );
        assertReadTableMatchesEvents( note.id() );

    }

    private Note groceries() {
        return createNote.execute( new CreateNoteCommand( OWNER, "Groceries", null, NoteType.LIST, List.of( "Milk", "Eggs" ) ) );
    }

    private Note replayed( UUID id ) {
        return events.loadEvents( id, OWNER ).note().orElseThrow();
    }

    private void assertReadTableMatchesEvents( UUID id ) {
        var note = replayed( id );
        var row = loadNoteDetailsPort.loadById( id ).orElseThrow();

        assertThat( new Note( row.id(), row.title(), row.content(), row.type(), row.items() ) ).isEqualTo( note );
    }

    private List<Future<Note>> collide( Callable<Note> first, Callable<Note> second ) throws Exception {
        events.collideOnNextTwoLoads();

        try ( var executor = Executors.newFixedThreadPool( 2 ) ) {
            return executor.invokeAll( List.of( first, second ), 30, TimeUnit.SECONDS );
        }
    }

    // No @TestConfiguration on purpose: NotesConfiguration's component scan would then pick this up in
    // every other test of the notes feature. Unannotated, it only exists where it is @Import-ed.
    static class CollidingLoads {

        @Bean
        @Primary
        CollidingLoadNoteEventsPort collidingLoadNoteEventsPort( @Qualifier( "noteEventStoreAdapter" ) LoadNoteEventsPort delegate ) {
            return new CollidingLoadNoteEventsPort( delegate );
        }

        @Bean
        @Primary
        HeldUpdateNoteProjectionPort heldUpdateNoteProjectionPort( @Qualifier( "notesPersistenceAdapter" ) UpdateNoteProjectionPort delegate ) {
            return new HeldUpdateNoteProjectionPort( delegate );
        }

    }

    // Holds two callers at their first load until both have read the same history, so every run
    // produces the collision instead of only an unlucky one.
    static class CollidingLoadNoteEventsPort implements LoadNoteEventsPort {

        private final LoadNoteEventsPort delegate;
        private final CyclicBarrier bothLoaded = new CyclicBarrier( 2 );
        private final AtomicInteger loadsToHold = new AtomicInteger();

        CollidingLoadNoteEventsPort( LoadNoteEventsPort delegate ) {
            this.delegate = delegate;
        }

        void collideOnNextTwoLoads() {
            loadsToHold.set( 2 );
        }

        @Override
        public NoteHistory loadEvents( UUID noteId, String owner ) {
            var events = delegate.loadEvents( noteId, owner );

            if ( loadsToHold.getAndDecrement() > 0 ) {
                try {
                    bothLoaded.await( 10, TimeUnit.SECONDS );
                } catch ( Exception e ) {
                    throw new IllegalStateException( "the second caller never loaded the note", e );
                }
            }

            return events;
        }

    }

    static class HeldUpdateNoteProjectionPort implements UpdateNoteProjectionPort {

        private final UpdateNoteProjectionPort delegate;
        private final AtomicBoolean holdNext = new AtomicBoolean();
        private final CountDownLatch anotherUpdateDone = new CountDownLatch( 1 );

        HeldUpdateNoteProjectionPort( UpdateNoteProjectionPort delegate ) {
            this.delegate = delegate;
        }

        void holdNextUpdate() {
            holdNext.set( true );
        }

        @Override
        public void updateProjection( UUID id, String title, String content, String owner, Instant occurredAt ) {
            if ( holdNext.getAndSet( false ) ) {
                try {
                    // Times out when the other edit is correctly made to wait for this one.
                    anotherUpdateDone.await( 1, TimeUnit.SECONDS );
                } catch ( InterruptedException e ) {
                    throw new IllegalStateException( e );
                }
                delegate.updateProjection( id, title, content, owner, occurredAt );
            } else {
                delegate.updateProjection( id, title, content, owner, occurredAt );
                anotherUpdateDone.countDown();
            }
        }

    }

}
