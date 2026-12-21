package com.broadcom.springconsulting.springnotes.notes.application.port.in;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteDetails;
import org.springframework.modulith.NamedInterface;

import java.util.List;
import java.util.UUID;

/**
 * Pages through every note of every owner in id order (ids are time-ordered UUIDs, so this is
 * oldest first). Part of the notes module's {@code api} named interface, for in-process bulk
 * consumers such as chat's start-up index backfill - never for end-user requests. Pass the last
 * id of the previous page as {@code after}; {@code null} starts from the beginning.
 */
@NamedInterface( "api" )
public interface LoadAllNoteDetailsUseCase {

    List<NoteDetails> execute( LoadAllNoteDetailsCommand command );

    record LoadAllNoteDetailsCommand( UUID after, int limit ) {

        public static final int DEFAULT_LIMIT = 100;

        public LoadAllNoteDetailsCommand {
            if ( limit <= 0 ) limit = DEFAULT_LIMIT;
        }

    }

}
