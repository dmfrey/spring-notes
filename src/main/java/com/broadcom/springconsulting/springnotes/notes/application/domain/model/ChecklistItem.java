package com.broadcom.springconsulting.springnotes.notes.application.domain.model;

import org.springframework.modulith.NamedInterface;

import java.util.UUID;

@NamedInterface( { "api", "events" } )
public record ChecklistItem( UUID id, String text, boolean checked ) {
}
