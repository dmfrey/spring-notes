package com.broadcom.springconsulting.springnotes.chat.application.port.out;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Where chat reads the notes it indexes from. The implementation crosses the module boundary to
 * notes, and translates what it gets into this port's own {@link NoteSource} - chat's domain and
 * ports never see a notes type.
 */
public interface LoadNoteSourcePort {

    Optional<NoteSource> loadNote( UUID noteId );

    // Every note of every owner in id order, starting after the given id (null = from the start).
    List<NoteSource> loadNotes( UUID after, int limit );

    // content is already flattened to searchable text (a checklist becomes "- [ ] milk" lines).
    record NoteSource( UUID id, String owner, String title, String content ) {}

}
