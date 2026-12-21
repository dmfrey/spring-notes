/**
 * Input ports: one {@code <Verb><Feature>UseCase} interface per use case, with an inner
 * {@code Command} record. {@code LoadNoteDetailsUseCase} and {@code LoadAllNoteDetailsUseCase} are
 * the only ones published to other modules (named interface {@code api}); the rest serve this
 * module's own REST adapter.
 */
package com.broadcom.springconsulting.springnotes.notes.application.port.in;
