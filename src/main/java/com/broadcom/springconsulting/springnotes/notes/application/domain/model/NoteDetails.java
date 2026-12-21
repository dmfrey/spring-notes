package com.broadcom.springconsulting.springnotes.notes.application.domain.model;

import org.springframework.modulith.NamedInterface;

import java.util.List;
import java.util.UUID;

/**
 * A note's current state as other modules may see it - the read-side half of the notes module's
 * published language (its events are the write-side half, see the {@code events} named interface).
 * Unlike {@link Note}, which is what the notes API hands to its own callers, this carries the
 * {@code owner}: it exists for in-process consumers such as chat's search index, which must scope
 * what it stores per owner. It is deliberately a snapshot, not an aggregate - callers get no way to
 * change a note through it.
 */
@NamedInterface( "api" )
public record NoteDetails( UUID id, String owner, String title, String content, NoteType type, List<ChecklistItem> items ) {
}
