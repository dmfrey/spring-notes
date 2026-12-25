package com.broadcom.springconsulting.springnotes.notes.application.domain.model;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteEvent;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * One note's events, oldest first, and the version they add up to. A change is decided on what the
 * history says and is only valid for that version: if the note has moved on by the time the change
 * is stored, storing it fails with {@link ConcurrentNoteChangeException}.
 */
public record NoteHistory( long version, List<NoteEvent> events ) {

    public static final long NEW_NOTE = 0;

    public NoteHistory {
        events = List.copyOf( events );
    }

    public Optional<Note> note() {
        return NoteAggregate.hydrate( events );
    }

    public NoteHistory append( NoteEvent event ) {
        return new NoteHistory( version + 1, Stream.concat( events.stream(), Stream.of( event ) ).toList() );
    }

}
