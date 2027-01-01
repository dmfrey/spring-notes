package com.broadcom.springconsulting.springnotes.notes.application.domain.model;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.ChecklistUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteDeleted;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteEvent;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteUpdated;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A note, and the only place that decides whether a change to one is allowed.
 * <p>
 * Changing a note takes two steps. A decision method ({@link #create}, {@link #edit}, {@link #addItem}
 * and so on) checks the rules and returns the event that records the change, or throws. {@link #apply}
 * then turns that event into the note's next state.
 * <p>
 * {@code apply} and the constructor check nothing, on purpose: a stored event has already happened, so
 * a note must still load if it was stored before a rule existed.
 */
public record Note( UUID id, String title, String content, NoteType type, List<ChecklistItem> items ) {

    // What the read table's title column holds. Longer titles would fail there, after the rules had said yes.
    static final int MAX_TITLE_LENGTH = 255;

    public static NoteCreated create( UUID id, String owner, String title, String content, NoteType type, List<ChecklistItem> items, Instant now ) {
        requireTitle( title );
        requireContent( content, type );

        if ( type != NoteType.LIST && !items.isEmpty() ) {
            throw new IllegalArgumentException( "items are only allowed on a checklist" );
        }

        if ( type == NoteType.LIST && items.isEmpty() ) {
            throw new IllegalArgumentException( "items must not be empty" );
        }

        items.forEach( item -> requireText( item.text(), "item text" ) );

        return new NoteCreated( id, owner, title, content, type, items, now );
    }

    // Replaces both, so a checklist edited without content loses any it had.
    public NoteUpdated edit( String newTitle, String newContent, Instant now ) {
        requireTitle( newTitle );
        requireContent( newContent, type );

        return new NoteUpdated( id, newTitle, newContent, now );
    }

    // Only adding asks for a checklist. A text note stored with items, from before that was refused, can
    // still have them checked, reordered and removed.
    public ChecklistUpdated addItem( UUID itemId, String text, Instant now ) {
        if ( type != NoteType.LIST ) {
            throw new IllegalArgumentException( "items are only allowed on a checklist" );
        }

        requireText( text, "item text" );

        return new ChecklistUpdated( id, ChecklistAction.ITEM_ADDED, itemId, text, null, null, now );
    }

    public ChecklistUpdated removeItem( UUID itemId, Instant now ) {
        requireItem( itemId );

        return new ChecklistUpdated( id, ChecklistAction.ITEM_REMOVED, itemId, null, null, null, now );
    }

    // Sets the state asked for rather than flipping the current one, so repeating it is harmless.
    public ChecklistUpdated setItemChecked( UUID itemId, boolean checked, Instant now ) {
        requireItem( itemId );

        return new ChecklistUpdated( id, ChecklistAction.ITEM_TOGGLED, itemId, null, checked, null, now );
    }

    // The new order must name exactly the current items: leaving one out would silently drop it, and an
    // unknown id would inject garbage.
    public ChecklistUpdated reorderItems( List<UUID> orderedItemIds, Instant now ) {
        if ( orderedItemIds == null || orderedItemIds.isEmpty() ) {
            throw new IllegalArgumentException( "orderedItemIds must not be empty" );
        }

        var currentIds = items.stream().map( ChecklistItem::id ).collect( Collectors.toSet() );

        if ( orderedItemIds.size() != items.size() || !currentIds.equals( new HashSet<>( orderedItemIds ) ) ) {
            throw new IllegalArgumentException( "orderedItemIds must be exactly a permutation of the note's current item ids" );
        }

        return new ChecklistUpdated( id, ChecklistAction.ITEMS_REORDERED, null, null, null, orderedItemIds, now );
    }

    public NoteDeleted delete( Instant now ) {
        return new NoteDeleted( id, now );
    }

    // Expects one note's events, oldest first. Empty if there are none, or the note was deleted.
    public static Optional<Note> replay( List<NoteEvent> events ) {
        Optional<Note> note = Optional.empty();

        for ( NoteEvent event : events ) {
            note = event instanceof NoteCreated created
                    ? Optional.of( from( created ) )
                    : note.flatMap( current -> current.apply( event ) );
        }

        return note;
    }

    public static Note from( NoteCreated created ) {
        return new Note( created.noteId(), created.title(), created.content(), created.type(), created.items() );
    }

    // Empty once the note is deleted.
    public Optional<Note> apply( NoteEvent event ) {
        return switch ( event ) {
            case NoteCreated created -> Optional.of( from( created ) );
            case NoteUpdated updated -> Optional.of( new Note( id, updated.title(), updated.content(), type, items ) );
            case ChecklistUpdated updated -> Optional.of( apply( updated ) );
            case NoteDeleted ignored -> Optional.empty();
        };
    }

    public Note apply( ChecklistUpdated event ) {
        var changed = switch ( event.action() ) {
            case ITEM_ADDED -> Stream.concat( items.stream(), Stream.of( new ChecklistItem( event.itemId(), event.text(), false ) ) ).toList();
            case ITEM_REMOVED -> items.stream()
                    .filter( item -> !item.id().equals( event.itemId() ) )
                    .toList();
            case ITEM_TOGGLED -> items.stream()
                    .map( item -> item.id().equals( event.itemId() ) ? new ChecklistItem( item.id(), item.text(), event.checked() ) : item )
                    .toList();
            // An old reorder can name an item that a change stored just before it had removed.
            case ITEMS_REORDERED -> {
                var byId = items.stream().collect( Collectors.toMap( ChecklistItem::id, item -> item ) );
                yield event.orderedItemIds().stream().map( byId::get ).filter( Objects::nonNull ).toList();
            }
        };

        return new Note( id, title, content, type, changed );
    }

    private void requireItem( UUID itemId ) {
        if ( items.stream().noneMatch( item -> item.id().equals( itemId ) ) ) {
            throw new ChecklistItemNotFoundException( id, itemId );
        }
    }

    private static void requireTitle( String title ) {
        requireText( title, "title" );

        // Counted the way Postgres counts, so an emoji is one character and not two.
        if ( title.codePointCount( 0, title.length() ) > MAX_TITLE_LENGTH ) {
            throw new IllegalArgumentException( "title must not be longer than " + MAX_TITLE_LENGTH + " characters" );
        }
    }

    // A checklist says what it has to say in its items, so its content is optional.
    private static void requireContent( String content, NoteType type ) {
        if ( type != NoteType.LIST ) {
            requireText( content, "content" );
        }
    }

    private static void requireText( String value, String name ) {
        if ( value == null || value.isBlank() ) {
            throw new IllegalArgumentException( name + " must not be blank" );
        }
    }

}
