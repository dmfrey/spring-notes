/**
 * The <b>chat</b> application module: answers a user's questions about their own notes by
 * retrieving the most relevant ones from a pgvector index and handing them to a local LLM.
 *
 * <p>Inside the module the code is a hexagon ({@code adapter} - {@code application.port} -
 * {@code application.domain}), enforced by {@code ArchitectureTest}; chat's domain and ports
 * know nothing about notes. Between modules it is a pure consumer: it publishes nothing, so
 * nothing outside depends on it, and it may use exactly two things from the notes module:
 * <ul>
 *   <li>{@code notes :: events} - react to {@code NoteEvent}s with an
 *       {@code @ApplicationModuleListener} ({@code adapter.in.event}) that keeps the index in step;</li>
 *   <li>{@code notes :: api} - read a note's current state, or page through all of them for the
 *       start-up backfill, via the {@code adapter.out.notes} anti-corruption adapter.</li>
 * </ul>
 * Chat owns the {@code vector_store} and {@code AI_SESSION*} tables and never reads the notes
 * tables - a rule neither Spring Modulith nor ArchUnit can check (they see types, not SQL), so it
 * is a review convention: if chat needs something from notes, add it to notes' {@code api}.
 */
@org.springframework.modulith.ApplicationModule(
        displayName = "Chat",
        allowedDependencies = { "notes :: events", "notes :: api" }
)
package com.broadcom.springconsulting.springnotes.chat;
