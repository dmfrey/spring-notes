package com.broadcom.springconsulting.springnotes.chat.application.domain.service;

import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase.SyncNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadIndexedNoteIdsPort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadNoteSourcePort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadNoteSourcePort.NoteSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

// Backfill for notes that have no index entry yet - ones that predate the chat feature, or whose
// index event was lost. Safe to run on every startup indefinitely: it only ever touches notes that
// still lack an entry. Pages through every note via the notes module's API and asks the vector
// store which of each page it already holds, rather than joining the two tables in SQL - chat does
// not read notes' tables.
//
// It indexes by calling SyncNoteIndexUseCase with just the id, not by writing the page's content:
// the page was read a moment ago, and a note edited since then would otherwise be indexed with its
// old text on top of the newer entry an event handler may already have written. The use case
// re-reads the note under the per-note lock.
@Component
class NoteIndexBackfillRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger( NoteIndexBackfillRunner.class );
    static final int PAGE_SIZE = 100;

    private final LoadNoteSourcePort loadNoteSourcePort;
    private final LoadIndexedNoteIdsPort loadIndexedNoteIdsPort;
    private final SyncNoteIndexUseCase syncNoteIndexUseCase;

    NoteIndexBackfillRunner( LoadNoteSourcePort loadNoteSourcePort, LoadIndexedNoteIdsPort loadIndexedNoteIdsPort, SyncNoteIndexUseCase syncNoteIndexUseCase ) {
        this.loadNoteSourcePort = loadNoteSourcePort;
        this.loadIndexedNoteIdsPort = loadIndexedNoteIdsPort;
        this.syncNoteIndexUseCase = syncNoteIndexUseCase;
    }

    @Override
    public void run( ApplicationArguments args ) {
        int indexed = 0;
        var page = loadNoteSourcePort.loadNotes( null, PAGE_SIZE );

        while ( !page.isEmpty() ) {
            indexed += indexMissing( page );

            // A short page is the last one, so don't query for another.
            page = page.size() < PAGE_SIZE
                    ? List.of()
                    : loadNoteSourcePort.loadNotes( page.getLast().id(), PAGE_SIZE );
        }

        if ( indexed > 0 ) {
            log.info( "Indexed {} pre-existing note(s) for chat retrieval", indexed );
        }
    }

    private int indexMissing( List<NoteSource> page ) {
        var alreadyIndexed = loadIndexedNoteIdsPort.loadIndexedIds( page.stream().map( NoteSource::id ).toList() );
        int indexed = 0;

        for ( var note : page ) {
            if ( !alreadyIndexed.contains( note.id() ) ) {
                syncNoteIndexUseCase.execute( new SyncNoteIndexCommand( note.id() ) );
                indexed++;
            }
        }

        return indexed;
    }

}
