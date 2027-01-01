package com.broadcom.springconsulting.springnotes.notes.adapter.in.endpoint;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ChecklistItem;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ChecklistItemNotFoundException;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ConcurrentNoteChangeException;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.Note;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteNotFoundException;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteSlice;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteEvent;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.AddChecklistItemUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.CreateNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.DeleteNoteUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNoteHistoryUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNotesUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.RemoveChecklistItemUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.ReorderChecklistItemsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.ToggleChecklistItemUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.UpdateNoteUseCase;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping( "/notes" )
class NotesEndpoint {

    private static final Logger log = LoggerFactory.getLogger( NotesEndpoint.class );

    private final LoadNotesUseCase loadNotesUseCase;
    private final LoadNoteHistoryUseCase loadNoteHistoryUseCase;
    private final CreateNoteUseCase createNoteUseCase;
    private final UpdateNoteUseCase updateNoteUseCase;
    private final DeleteNoteUseCase deleteNoteUseCase;
    private final AddChecklistItemUseCase addChecklistItemUseCase;
    private final RemoveChecklistItemUseCase removeChecklistItemUseCase;
    private final ToggleChecklistItemUseCase toggleChecklistItemUseCase;
    private final ReorderChecklistItemsUseCase reorderChecklistItemsUseCase;

    NotesEndpoint(
            LoadNotesUseCase loadNotesUseCase,
            LoadNoteHistoryUseCase loadNoteHistoryUseCase,
            CreateNoteUseCase createNoteUseCase,
            UpdateNoteUseCase updateNoteUseCase,
            DeleteNoteUseCase deleteNoteUseCase,
            AddChecklistItemUseCase addChecklistItemUseCase,
            RemoveChecklistItemUseCase removeChecklistItemUseCase,
            ToggleChecklistItemUseCase toggleChecklistItemUseCase,
            ReorderChecklistItemsUseCase reorderChecklistItemsUseCase
    ) {
        this.loadNotesUseCase = loadNotesUseCase;
        this.loadNoteHistoryUseCase = loadNoteHistoryUseCase;
        this.createNoteUseCase = createNoteUseCase;
        this.updateNoteUseCase = updateNoteUseCase;
        this.deleteNoteUseCase = deleteNoteUseCase;
        this.addChecklistItemUseCase = addChecklistItemUseCase;
        this.removeChecklistItemUseCase = removeChecklistItemUseCase;
        this.toggleChecklistItemUseCase = toggleChecklistItemUseCase;
        this.reorderChecklistItemsUseCase = reorderChecklistItemsUseCase;
    }

    @GetMapping( version = "1+" )
    NoteSliceResponse loadNotes(
            @RequestParam( required = false ) UUID cursor,
            @RequestParam( defaultValue = "25" ) int limit,
            @AuthenticationPrincipal Jwt jwt
    ) {
        log.debug( "Loading notes with cursor {} and limit {}", cursor, limit );

        return NoteSliceResponse.from( loadNotesUseCase.execute( new LoadNotesUseCase.LoadNotesCommand( jwt.getSubject(), cursor, limit ) ) );
    }

    @PostMapping( version = "1+" )
    ResponseEntity<NoteResponse> createNote(
            @RequestBody CreateNoteRequest request,
            @AuthenticationPrincipal Jwt jwt,
            UriComponentsBuilder uriBuilder
    ) {
        log.debug( "Creating note for owner {}", jwt.getSubject() );

        var note = createNoteUseCase.execute( new CreateNoteUseCase.CreateNoteCommand( jwt.getSubject(), request.title(), request.content(), request.type(), request.items() ) );
        var location = uriBuilder.path( "/{id}" ).buildAndExpand( note.id() ).toUri();

        return ResponseEntity.created( location ).body( NoteResponse.from( note ) );
    }

    // The one place that returns domain types as they are: an event's JSON is already a fixed format,
    // because the same JSON is stored and published.
    @GetMapping( value = "/{id}/events", version = "1+" )
    List<NoteEvent> loadNoteHistory(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt
    ) {
        log.debug( "Loading history for note {}", id );

        return loadNoteHistoryUseCase.execute( new LoadNoteHistoryUseCase.LoadNoteHistoryCommand( id, jwt.getSubject() ) );
    }

    @PutMapping( value = "/{id}", version = "1+" )
    ResponseEntity<NoteResponse> updateNote(
            @PathVariable UUID id,
            @RequestBody UpdateNoteRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        log.debug( "Updating note {}", id );

        var note = updateNoteUseCase.execute( new UpdateNoteUseCase.UpdateNoteCommand( id, jwt.getSubject(), request.title(), request.content() ) );

        return ResponseEntity.ok( NoteResponse.from( note ) );
    }

    @DeleteMapping( value = "/{id}", version = "1+" )
    ResponseEntity<Void> deleteNote(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt
    ) {
        log.debug( "Deleting note {}", id );

        deleteNoteUseCase.execute( new DeleteNoteUseCase.DeleteNoteCommand( id, jwt.getSubject() ) );

        return ResponseEntity.noContent().build();
    }

    @PostMapping( value = "/{id}/items", version = "1+" )
    ResponseEntity<NoteResponse> addChecklistItem(
            @PathVariable UUID id,
            @RequestBody AddChecklistItemRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        log.debug( "Adding checklist item to note {}", id );

        var note = addChecklistItemUseCase.execute( new AddChecklistItemUseCase.AddChecklistItemCommand( id, jwt.getSubject(), request.text() ) );

        return ResponseEntity.ok( NoteResponse.from( note ) );
    }

    @DeleteMapping( value = "/{id}/items/{itemId}", version = "1+" )
    ResponseEntity<NoteResponse> removeChecklistItem(
            @PathVariable UUID id,
            @PathVariable UUID itemId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        log.debug( "Removing checklist item {} from note {}", itemId, id );

        var note = removeChecklistItemUseCase.execute( new RemoveChecklistItemUseCase.RemoveChecklistItemCommand( id, jwt.getSubject(), itemId ) );

        return ResponseEntity.ok( NoteResponse.from( note ) );
    }

    @PatchMapping( value = "/{id}/items/{itemId}/toggle", version = "1+" )
    ResponseEntity<NoteResponse> toggleChecklistItem(
            @PathVariable UUID id,
            @PathVariable UUID itemId,
            @RequestBody ToggleChecklistItemRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        log.debug( "Toggling checklist item {} on note {}", itemId, id );

        var note = toggleChecklistItemUseCase.execute( new ToggleChecklistItemUseCase.ToggleChecklistItemCommand( id, jwt.getSubject(), itemId, request.checked() ) );

        return ResponseEntity.ok( NoteResponse.from( note ) );
    }

    @PutMapping( value = "/{id}/items", version = "1+" )
    ResponseEntity<NoteResponse> reorderChecklistItems(
            @PathVariable UUID id,
            @RequestBody ReorderChecklistItemsRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        log.debug( "Reordering checklist items on note {}", id );

        var note = reorderChecklistItemsUseCase.execute( new ReorderChecklistItemsUseCase.ReorderChecklistItemsCommand( id, jwt.getSubject(), request.orderedItemIds() ) );

        return ResponseEntity.ok( NoteResponse.from( note ) );
    }

    @ExceptionHandler( IllegalArgumentException.class )
    ResponseEntity<Void> handleValidation() {
        return ResponseEntity.badRequest().build();
    }

    @ExceptionHandler( { NoteNotFoundException.class, ChecklistItemNotFoundException.class } )
    ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }

    // Only reached when the note kept changing through every retry.
    @ExceptionHandler( ConcurrentNoteChangeException.class )
    ResponseEntity<Void> handleConflict() {
        return ResponseEntity.status( HttpStatus.CONFLICT ).build();
    }

    record CreateNoteRequest( String title, String content, NoteType type, List<String> items ) {}

    record UpdateNoteRequest( String title, String content ) {}

    record AddChecklistItemRequest( String text ) {}

    record ToggleChecklistItemRequest( boolean checked ) {}

    record ReorderChecklistItemsRequest( List<UUID> orderedItemIds ) {}

    record NoteSliceResponse( List<NoteResponse> notes, @JsonInclude( JsonInclude.Include.NON_NULL ) UUID nextCursor ) {

        static NoteSliceResponse from( NoteSlice slice ) {
            return new NoteSliceResponse( slice.notes().stream().map( NoteResponse::from ).toList(), slice.nextCursor() );
        }

    }

    record NoteResponse( UUID id, String title, String content, NoteType type, List<ChecklistItemResponse> items ) {

        static NoteResponse from( Note note ) {
            return new NoteResponse( note.id(), note.title(), note.content(), note.type(), note.items().stream().map( ChecklistItemResponse::from ).toList() );
        }

    }

    record ChecklistItemResponse( UUID id, String text, boolean checked ) {

        static ChecklistItemResponse from( ChecklistItem item ) {
            return new ChecklistItemResponse( item.id(), item.text(), item.checked() );
        }

    }

}
