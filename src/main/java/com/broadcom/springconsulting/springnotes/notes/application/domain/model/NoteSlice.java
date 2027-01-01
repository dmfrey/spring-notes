package com.broadcom.springconsulting.springnotes.notes.application.domain.model;

import java.util.List;
import java.util.UUID;

public record NoteSlice( List<Note> notes, UUID nextCursor ) {
}
