package com.broadcom.springconsulting.springnotes.notes.application.domain.model;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.ChecklistUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteDeleted;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NoteHistoryTest {

    static final Instant NOW = Instant.parse( "2026-01-01T00:00:00Z" );

    final UUID noteId = UUID.randomUUID();
    final ChecklistItem milk = new ChecklistItem( UUID.randomUUID(), "Milk", false );
    final NoteHistory groceries = new NoteHistory( 1, List.of(
            new NoteCreated( noteId, "owner", "Groceries", null, NoteType.LIST, List.of( milk ), NOW ) ) );

    @Test
    void note_withoutEvents_isEmpty() {

        assertThat( new NoteHistory( NoteHistory.NEW_NOTE, List.of() ).note() ).isEmpty();

    }

    @Test
    void append_movesToTheNextVersionAndAppliesTheEvent() {

        var checked = groceries.append( new ChecklistUpdated( noteId, ChecklistAction.ITEM_TOGGLED, milk.id(), null, true, null, NOW ) );

        assertThat( checked.version() ).isEqualTo( 2 );
        assertThat( checked.note().orElseThrow().items() ).containsExactly( new ChecklistItem( milk.id(), "Milk", true ) );

    }

    @Test
    void append_leavesTheOriginalHistoryUnchanged() {

        groceries.append( new NoteDeleted( noteId, NOW ) );

        assertThat( groceries.version() ).isEqualTo( 1 );
        assertThat( groceries.note() ).isPresent();

    }

    @Test
    void note_afterADelete_isEmpty() {

        assertThat( groceries.append( new NoteDeleted( noteId, NOW ) ).note() ).isEmpty();

    }

}
