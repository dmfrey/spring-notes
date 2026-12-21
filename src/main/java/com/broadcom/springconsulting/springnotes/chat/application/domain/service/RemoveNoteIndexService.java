package com.broadcom.springconsulting.springnotes.chat.application.domain.service;

import com.broadcom.springconsulting.springnotes.chat.application.port.in.RemoveNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.RemoveNoteIndexPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
class RemoveNoteIndexService implements RemoveNoteIndexUseCase {

    private static final Logger log = LoggerFactory.getLogger( RemoveNoteIndexService.class );

    private final RemoveNoteIndexPort removeNoteIndexPort;
    private final NoteIndexLocks locks;

    RemoveNoteIndexService( RemoveNoteIndexPort removeNoteIndexPort, NoteIndexLocks locks ) {
        this.removeNoteIndexPort = removeNoteIndexPort;
        this.locks = locks;
    }

    @Override
    public void execute( RemoveNoteIndexCommand command ) {
        log.debug( "Removing index for note {}", command.noteId() );

        // Shares the lock with SyncNoteIndexService so a slow, earlier index write cannot land after this removal.
        locks.runExclusively( command.noteId(), () -> removeNoteIndexPort.remove( command.noteId() ) );
    }

}
