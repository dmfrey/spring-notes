package com.broadcom.springconsulting.springnotes.notes.application.domain.model;

import org.springframework.modulith.NamedInterface;

@NamedInterface( { "api", "events" } )
public enum NoteType {
    TEXT,
    LIST
}
