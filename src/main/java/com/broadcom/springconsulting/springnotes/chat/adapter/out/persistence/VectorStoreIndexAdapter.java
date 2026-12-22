package com.broadcom.springconsulting.springnotes.chat.adapter.out.persistence;

import com.broadcom.springconsulting.springnotes.chat.application.port.out.IndexNotePort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadIndexedNoteIdsPort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.RemoveNoteIndexPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// Document ids are always the note's own UUID (as a string), never Spring AI's random default -
// PgVectorStore's INSERT is "ON CONFLICT (id) DO UPDATE", so add() is naturally an idempotent
// upsert. That matters here specifically because NoteIndexEventListener's delivery is
// at-least-once (a failed publication is resubmitted): without a deterministic id, redelivery
// would silently duplicate a note's content in retrieval results.
//
// This adapter only ever touches chat's own table (vector_store). Anything it needs to know about
// a note comes in through its arguments or through LoadNoteSourcePort - never from the notes table.
@Repository
class VectorStoreIndexAdapter implements IndexNotePort, RemoveNoteIndexPort, LoadIndexedNoteIdsPort {

    private static final Logger log = LoggerFactory.getLogger( VectorStoreIndexAdapter.class );

    private final VectorStore vectorStore;
    private final NamedParameterJdbcTemplate jdbcTemplate;

    VectorStoreIndexAdapter( VectorStore vectorStore, NamedParameterJdbcTemplate jdbcTemplate ) {
        this.vectorStore = vectorStore;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void index( UUID noteId, String owner, String title, String content ) {
        log.debug( "Indexing note {} for owner {}", noteId, owner );

        vectorStore.add( List.of( toDocument( noteId, owner, title, content ) ) );
    }

    @Override
    public void remove( UUID noteId ) {
        log.debug( "Removing index for note {}", noteId );

        vectorStore.delete( List.of( noteId.toString() ) );
    }

    @Override
    public Set<UUID> loadIndexedIds( Collection<UUID> noteIds ) {
        if ( noteIds.isEmpty() ) {
            return Set.of();
        }

        log.debug( "Checking which of {} notes are already indexed", noteIds.size() );

        var params = new MapSqlParameterSource().addValue( "ids", noteIds );

        // vector_store.id is the primary key, so this is an index lookup.
        return new HashSet<>( jdbcTemplate.queryForList( "SELECT id FROM vector_store WHERE id IN (:ids)", params, UUID.class ) );
    }

    private static Document toDocument( UUID noteId, String owner, String title, String content ) {
        return new Document( noteId.toString(), content, Map.of( "owner", owner, "title", title ) );
    }

}
