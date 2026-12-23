package com.broadcom.springconsulting.springnotes.chat.application.domain.service;

import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.IndexNotePort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadNoteSourcePort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.RemoveNoteIndexPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
class SyncNoteIndexService implements SyncNoteIndexUseCase {

    private static final Logger log = LoggerFactory.getLogger( SyncNoteIndexService.class );

    private final LoadNoteSourcePort loadNoteSourcePort;
    private final IndexNotePort indexNotePort;
    private final RemoveNoteIndexPort removeNoteIndexPort;
    private final NoteIndexLocks locks;

    SyncNoteIndexService( LoadNoteSourcePort loadNoteSourcePort, IndexNotePort indexNotePort, RemoveNoteIndexPort removeNoteIndexPort, NoteIndexLocks locks ) {
        this.loadNoteSourcePort = loadNoteSourcePort;
        this.indexNotePort = indexNotePort;
        this.removeNoteIndexPort = removeNoteIndexPort;
        this.locks = locks;
    }

    @Override
    public void execute( SyncNoteIndexCommand command ) {
        // The read and the write must be one critical section - see NoteIndexLocks.
        locks.runExclusively( command.noteId(), () -> sync( command ) );
    }

    private void sync( SyncNoteIndexCommand command ) {
        loadNoteSourcePort.loadNote( command.noteId() ).ifPresentOrElse(
                note -> {
                    log.debug( "Indexing note {} for owner {}", note.id(), note.owner() );

                    indexNotePort.index( note.id(), note.owner(), note.title(), note.content() );
                },
                () -> {
                    // Deleted after the triggering event was published (or the event arrived after
                    // the delete's own): whatever index entry is left over is stale.
                    log.debug( "Note {} no longer exists - dropping any index entry", command.noteId() );

                    removeNoteIndexPort.remove( command.noteId() );
                }
        );
    }

}
