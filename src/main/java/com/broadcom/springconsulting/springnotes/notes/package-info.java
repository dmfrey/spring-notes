/**
 * The <b>notes</b> application module: creating, editing and checklisting notes, event-sourced
 * through a {@code note_events} store with a synchronously maintained read projection.
 *
 * <p>Inside the module the code is laid out as a hexagon ({@code adapter} - {@code application.port}
 * - {@code application.domain}), enforced by {@code ArchitectureTest}. <b>Between</b> modules only
 * the two named interfaces below are visible - everything else in this module is internal, and
 * Spring Modulith's {@code ModularityTests} fails the build if another module reaches in:
 * <ul>
 *   <li>{@code events} - the {@code NoteEvent} family ({@code NoteCreated}, {@code NoteUpdated},
 *       {@code NoteDeleted}, {@code ChecklistUpdated}), published in-process through Spring's
 *       {@code ApplicationEventPublisher} by the event store each time one is appended. Consume them
 *       with {@code @ApplicationModuleListener}.</li>
 *   <li>{@code api} - two cross-owner read use cases ({@code LoadNoteDetailsUseCase},
 *       {@code LoadAllNoteDetailsUseCase}) and the {@code NoteDetails} they return, for modules that
 *       react to an event and need the note's current state.</li>
 * </ul>
 *
 * <p>This module depends on no other module ({@code allowedDependencies = {}}). It does not know
 * the chat module exists. The same events are also still published to the {@code notes.events}
 * RabbitMQ exchange through the {@code note_events} outbox, for consumers outside this application.
 */
@org.springframework.modulith.ApplicationModule(
        displayName = "Notes",
        allowedDependencies = {}
)
package com.broadcom.springconsulting.springnotes.notes;
