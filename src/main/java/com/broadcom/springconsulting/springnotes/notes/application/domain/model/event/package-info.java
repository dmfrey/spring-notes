/**
 * The notes module's published events - its write-side published language. Every record here is
 * also the persisted shape of a {@code note_events} row and the JSON body published to RabbitMQ,
 * so renaming or retyping a component is a data migration, not just a refactor (and a new subtype
 * needs a runtime reflection hint, see {@code NotesConfiguration.NoteEventRuntimeHints}).
 */
@org.springframework.modulith.NamedInterface( "events" )
package com.broadcom.springconsulting.springnotes.notes.application.domain.model.event;
