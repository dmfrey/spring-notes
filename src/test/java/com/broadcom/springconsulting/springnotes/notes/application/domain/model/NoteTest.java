package com.broadcom.springconsulting.springnotes.notes.application.domain.model;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.ChecklistUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteDeleted;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteUpdated;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NoteTest {

    static final Instant NOW = Instant.parse( "2026-01-01T00:00:00Z" );
    static final String OWNER = "owner";

    final UUID id = UUID.randomUUID();
    final ChecklistItem milk = new ChecklistItem( UUID.randomUUID(), "Milk", false );
    final ChecklistItem eggs = new ChecklistItem( UUID.randomUUID(), "Eggs", true );

    final Note text = new Note( id, "Title", "Content", NoteType.TEXT, List.of() );
    final Note checklist = new Note( id, "Groceries", null, NoteType.LIST, List.of( milk, eggs ) );

    @Test
    void create_aTextNote_recordsWhatWasAskedFor() {

        var event = Note.create( id, OWNER, "Title", "Content", NoteType.TEXT, List.of(), NOW );

        assertThat( event ).isEqualTo( new NoteCreated( id, OWNER, "Title", "Content", NoteType.TEXT, List.of(), NOW ) );
        assertThat( Note.from( event ) ).isEqualTo( text );

    }

    @Test
    void create_aChecklist_needsNoContent() {

        var event = Note.create( id, OWNER, "Groceries", null, NoteType.LIST, List.of( milk, eggs ), NOW );

        assertThat( Note.from( event ) ).isEqualTo( checklist );

    }

    @Test
    void create_withoutATitle_isRefused() {

        assertRefused( () -> Note.create( id, OWNER, null, "Content", NoteType.TEXT, List.of(), NOW ), "title" );
        assertRefused( () -> Note.create( id, OWNER, "  ", "Content", NoteType.TEXT, List.of(), NOW ), "title" );
        assertRefused( () -> Note.create( id, OWNER, "  ", null, NoteType.LIST, List.of( milk ), NOW ), "title" );

    }

    @Test
    void create_aTextNoteWithoutContent_isRefused() {

        assertRefused( () -> Note.create( id, OWNER, "Title", null, NoteType.TEXT, List.of(), NOW ), "content" );
        assertRefused( () -> Note.create( id, OWNER, "Title", "  ", NoteType.TEXT, List.of(), NOW ), "content" );

    }

    @Test
    void create_aChecklistWithoutItems_isRefused() {

        assertRefused( () -> Note.create( id, OWNER, "Groceries", null, NoteType.LIST, List.of(), NOW ), "items" );

    }

    @Test
    void create_aTextNoteWithItems_isRefused() {

        assertRefused( () -> Note.create( id, OWNER, "Title", "Content", NoteType.TEXT, List.of( milk ), NOW ), "only allowed on a checklist" );

    }

    @Test
    void create_aChecklistWithABlankItem_isRefused() {

        assertRefused( () -> Note.create( id, OWNER, "Groceries", null, NoteType.LIST, List.of( milk, item( "  " ) ), NOW ), "item text" );
        assertRefused( () -> Note.create( id, OWNER, "Groceries", null, NoteType.LIST, List.of( milk, item( null ) ), NOW ), "item text" );

    }

    @Test
    void aTitle_mayHave255Characters_andNoMore() {

        var longest = "x".repeat( 255 );
        var longestInEmoji = "\uD83D\uDCDD".repeat( 255 );

        assertThat( Note.create( id, OWNER, longest, "Content", NoteType.TEXT, List.of(), NOW ).title() ).isEqualTo( longest );
        assertThat( Note.create( id, OWNER, longestInEmoji, "Content", NoteType.TEXT, List.of(), NOW ).title() ).isEqualTo( longestInEmoji );
        assertThat( text.edit( longest, "Content", NOW ).title() ).isEqualTo( longest );

        assertRefused( () -> Note.create( id, OWNER, longest + "x", "Content", NoteType.TEXT, List.of(), NOW ), "255" );
        assertRefused( () -> Note.create( id, OWNER, longest + "x", null, NoteType.LIST, List.of( milk ), NOW ), "255" );
        assertRefused( () -> text.edit( longest + "x", "Content", NOW ), "255" );

    }

    @Test
    void edit_replacesTitleAndContentOnly() {

        var event = checklist.edit( "Weekly shop", "For Saturday", NOW );

        assertThat( event ).isEqualTo( new NoteUpdated( id, "Weekly shop", "For Saturday", NOW ) );
        assertThat( checklist.apply( event ) ).contains( new Note( id, "Weekly shop", "For Saturday", NoteType.LIST, List.of( milk, eggs ) ) );

    }

    @Test
    void edit_aChecklist_needsNoContent() {

        var event = checklist.edit( "Weekly shop", null, NOW );

        assertThat( event ).isEqualTo( new NoteUpdated( id, "Weekly shop", null, NOW ) );
        assertThat( checklist.apply( event ) ).contains( new Note( id, "Weekly shop", null, NoteType.LIST, List.of( milk, eggs ) ) );
        assertRefused( () -> checklist.edit( "  ", null, NOW ), "title" );

    }

    @Test
    void edit_aChecklistWithoutContent_clearsTheContentItHad() {

        var described = new Note( id, "Groceries", "For Saturday", NoteType.LIST, List.of( milk, eggs ) );

        assertThat( described.apply( described.edit( "Groceries", null, NOW ) ) ).contains( checklist );

    }

    @Test
    void aChecklistThatBecameEmpty_canStillBeEditedAndAddedTo() {

        var empty = new Note( id, "Groceries", null, NoteType.LIST, List.of() );

        assertThat( empty.apply( empty.edit( "Weekly shop", null, NOW ) ) ).contains( new Note( id, "Weekly shop", null, NoteType.LIST, List.of() ) );
        assertThat( empty.apply( empty.addItem( milk.id(), "Milk", NOW ) ).items() ).containsExactly( milk );

    }

    @Test
    void edit_aTextNoteWithoutATitleOrContent_isRefused() {

        assertRefused( () -> text.edit( null, "Content", NOW ), "title" );
        assertRefused( () -> text.edit( "  ", "Content", NOW ), "title" );
        assertRefused( () -> text.edit( "Title", null, NOW ), "content" );
        assertRefused( () -> text.edit( "Title", "  ", NOW ), "content" );

    }

    @Test
    void addItem_appendsAnUncheckedItem() {

        var breadId = UUID.randomUUID();

        var event = checklist.addItem( breadId, "Bread", NOW );

        assertThat( event ).isEqualTo( new ChecklistUpdated( id, ChecklistAction.ITEM_ADDED, breadId, "Bread", null, null, NOW ) );
        assertThat( checklist.apply( event ).items() ).containsExactly( milk, eggs, new ChecklistItem( breadId, "Bread", false ) );

    }

    @Test
    void addItem_withoutText_isRefused() {

        assertRefused( () -> checklist.addItem( UUID.randomUUID(), null, NOW ), "text" );
        assertRefused( () -> checklist.addItem( UUID.randomUUID(), "  ", NOW ), "text" );

    }

    @Test
    void addItem_toATextNote_isRefused() {

        assertRefused( () -> text.addItem( UUID.randomUUID(), "Bread", NOW ), "only allowed on a checklist" );

    }

    @Test
    void removeItem_leavesTheOthers() {

        var event = checklist.removeItem( milk.id(), NOW );

        assertThat( event ).isEqualTo( new ChecklistUpdated( id, ChecklistAction.ITEM_REMOVED, milk.id(), null, null, null, NOW ) );
        assertThat( checklist.apply( event ).items() ).containsExactly( eggs );

    }

    @Test
    void removeItem_mayEmptyTheChecklist() {

        var onlyMilk = new Note( id, "Groceries", null, NoteType.LIST, List.of( milk ) );

        assertThat( onlyMilk.apply( onlyMilk.removeItem( milk.id(), NOW ) ).items() ).isEmpty();

    }

    @Test
    void setItemChecked_setsTheStateAskedFor() {

        var event = checklist.setItemChecked( milk.id(), true, NOW );

        assertThat( event ).isEqualTo( new ChecklistUpdated( id, ChecklistAction.ITEM_TOGGLED, milk.id(), null, true, null, NOW ) );
        assertThat( checklist.apply( event ).items() ).containsExactly( new ChecklistItem( milk.id(), "Milk", true ), eggs );

    }

    @Test
    void setItemChecked_toTheCurrentState_changesNothing() {

        assertThat( checklist.apply( checklist.setItemChecked( eggs.id(), true, NOW ) ) ).isEqualTo( checklist );

    }

    @Test
    void anItemThatIsNotOnTheNote_cannotBeRemovedOrChecked() {

        var unknown = UUID.randomUUID();

        assertThatThrownBy( () -> checklist.removeItem( unknown, NOW ) ).isInstanceOf( ChecklistItemNotFoundException.class );
        assertThatThrownBy( () -> checklist.setItemChecked( unknown, true, NOW ) ).isInstanceOf( ChecklistItemNotFoundException.class );

    }

    @Test
    void reorderItems_putsTheItemsInTheOrderAskedFor() {

        var event = checklist.reorderItems( List.of( eggs.id(), milk.id() ), NOW );

        assertThat( event ).isEqualTo( new ChecklistUpdated( id, ChecklistAction.ITEMS_REORDERED, null, null, null, List.of( eggs.id(), milk.id() ), NOW ) );
        assertThat( checklist.apply( event ).items() ).containsExactly( eggs, milk );

    }

    @Test
    void reorderItems_notNamingExactlyTheCurrentItems_isRefused() {

        assertRefused( () -> checklist.reorderItems( null, NOW ), "orderedItemIds" );
        assertRefused( () -> checklist.reorderItems( List.of(), NOW ), "orderedItemIds" );
        assertRefused( () -> checklist.reorderItems( List.of( milk.id() ), NOW ), "orderedItemIds" );
        assertRefused( () -> checklist.reorderItems( List.of( milk.id(), milk.id() ), NOW ), "orderedItemIds" );
        assertRefused( () -> checklist.reorderItems( List.of( milk.id(), eggs.id(), milk.id() ), NOW ), "orderedItemIds" );
        assertRefused( () -> checklist.reorderItems( List.of( milk.id(), UUID.randomUUID() ), NOW ), "orderedItemIds" );
        assertRefused( () -> checklist.reorderItems( Arrays.asList( milk.id(), null ), NOW ), "orderedItemIds" );

    }

    @Test
    void delete_leavesNoNote() {

        var event = text.delete( NOW );

        assertThat( event ).isEqualTo( new NoteDeleted( id, NOW ) );
        assertThat( text.apply( event ) ).isEmpty();

    }

    @Test
    void aStoredNoteThatBreaksARule_stillLoads() {

        var stored = new NoteCreated( id, OWNER, "", null, NoteType.TEXT, List.of( item( " " ) ), NOW );
        var bread = item( "Bread" );
        var added = new ChecklistUpdated( id, ChecklistAction.ITEM_ADDED, bread.id(), "Bread", null, null, NOW );
        var tooLong = "x".repeat( 256 );
        var renamed = new NoteUpdated( id, tooLong, null, NOW );

        assertThat( Note.replay( List.of( stored, added, renamed ) ) )
                .contains( new Note( id, tooLong, null, NoteType.TEXT, List.of( stored.items().getFirst(), bread ) ) );

    }

    @Test
    void aTextNoteStoredWithItems_canStillHaveThemCheckedReorderedAndRemoved() {

        var stored = new Note( id, "Title", "Content", NoteType.TEXT, List.of( milk, eggs ) );

        assertThat( stored.apply( stored.setItemChecked( eggs.id(), false, NOW ) ).items() ).extracting( ChecklistItem::checked ).containsExactly( false, false );
        assertThat( stored.apply( stored.reorderItems( List.of( eggs.id(), milk.id() ), NOW ) ).items() ).containsExactly( eggs, milk );
        assertThat( stored.apply( stored.removeItem( milk.id(), NOW ) ).items() ).containsExactly( eggs );

    }

    private static ChecklistItem item( String text ) {
        return new ChecklistItem( UUID.randomUUID(), text, false );
    }

    private static void assertRefused( Runnable decision, String reason ) {
        assertThatThrownBy( decision::run )
                .isInstanceOf( IllegalArgumentException.class )
                .hasMessageContaining( reason );
    }

}
