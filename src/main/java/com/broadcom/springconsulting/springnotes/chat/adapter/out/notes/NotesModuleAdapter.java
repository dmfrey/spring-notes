package com.broadcom.springconsulting.springnotes.chat.adapter.out.notes;

import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadNoteSourcePort;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteDetails;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadAllNoteDetailsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadAllNoteDetailsUseCase.LoadAllNoteDetailsCommand;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNoteDetailsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNoteDetailsUseCase.LoadNoteDetailsCommand;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

// The anti-corruption layer between chat and the notes module: the only place chat's read side
// touches a notes type. It calls notes' published api (use cases, not tables) and translates
// NoteDetails into chat's own NoteSource - including flattening a checklist into the text that
// actually gets embedded, which is chat's concern, not notes'.
@Component
class NotesModuleAdapter implements LoadNoteSourcePort {

    private final LoadNoteDetailsUseCase loadNoteDetailsUseCase;
    private final LoadAllNoteDetailsUseCase loadAllNoteDetailsUseCase;

    NotesModuleAdapter( LoadNoteDetailsUseCase loadNoteDetailsUseCase, LoadAllNoteDetailsUseCase loadAllNoteDetailsUseCase ) {
        this.loadNoteDetailsUseCase = loadNoteDetailsUseCase;
        this.loadAllNoteDetailsUseCase = loadAllNoteDetailsUseCase;
    }

    @Override
    public Optional<NoteSource> loadNote( UUID noteId ) {
        return loadNoteDetailsUseCase.execute( new LoadNoteDetailsCommand( noteId ) ).map( NotesModuleAdapter::toSource );
    }

    @Override
    public List<NoteSource> loadNotes( UUID after, int limit ) {
        return loadAllNoteDetailsUseCase.execute( new LoadAllNoteDetailsCommand( after, limit ) ).stream()
                .map( NotesModuleAdapter::toSource )
                .toList();
    }

    private static NoteSource toSource( NoteDetails note ) {
        var content = note.type() == NoteType.LIST ? renderItems( note ) : note.content();

        return new NoteSource( note.id(), note.owner(), note.title(), content );
    }

    // "- [ ] milk" / "- [x] eggs", one per line.
    private static String renderItems( NoteDetails note ) {
        return note.items().stream()
                .map( item -> ( item.checked() ? "- [x] " : "- [ ] " ) + item.text() )
                .collect( Collectors.joining( "\n" ) );
    }

}
