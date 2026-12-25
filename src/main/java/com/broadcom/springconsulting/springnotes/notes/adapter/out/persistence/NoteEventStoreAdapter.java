package com.broadcom.springconsulting.springnotes.notes.adapter.out.persistence;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ConcurrentNoteChangeException;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteHistory;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteEvent;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.AppendNoteEventPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadNoteEventsPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.LoadUnpublishedNoteEventsPort;
import com.broadcom.springconsulting.springnotes.notes.application.port.out.MarkNoteEventPublishedPort;
import com.github.f4b6a3.uuid.UuidCreator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Hand-rolled with NamedParameterJdbcTemplate rather than a Spring Data JDBC repository:
// polymorphic NoteEvent payloads stored as JSONB are simpler to map explicitly with Jackson
// than to fit into Spring Data JDBC's converter model.
@Repository
class NoteEventStoreAdapter implements AppendNoteEventPort, LoadNoteEventsPort, LoadUnpublishedNoteEventsPort, MarkNoteEventPublishedPort {

    private static final Logger log = LoggerFactory.getLogger( NoteEventStoreAdapter.class );

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    NoteEventStoreAdapter( NamedParameterJdbcTemplate jdbcTemplate, ObjectMapper objectMapper ) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public void append( NoteEvent event, String owner, long expectedVersion ) {
        log.debug( "Appending {} for note {}", event.getClass().getSimpleName(), event.noteId() );

        var params = new MapSqlParameterSource()
                .addValue( "id", UuidCreator.getTimeOrderedEpoch() )
                .addValue( "aggregateId", event.noteId() )
                .addValue( "owner", owner )
                .addValue( "type", event.getClass().getSimpleName() )
                .addValue( "sequenceNumber", expectedVersion + 1 )
                .addValue( "payload", objectMapper.writeValueAsString( event ) )
                // pgjdbc's setObject() can't infer a SQL type for java.time.Instant - only
                // OffsetDateTime/LocalDateTime are handled directly (verified against the real
                // PgPreparedStatement source).
                .addValue( "occurredAt", event.occurredAt().atOffset( ZoneOffset.UTC ) );

        // The unique constraint on (aggregate_id, sequence_number) is what makes this check atomic:
        // of two changes decided on the same version, only one can take the next number.
        try {
            jdbcTemplate.update( """
                    INSERT INTO note_events (id, aggregate_id, owner, type, payload, sequence_number, occurred_at)
                    VALUES (:id, :aggregateId, :owner, :type, :payload::jsonb, :sequenceNumber, :occurredAt)
                    """, params );
        } catch ( DuplicateKeyException e ) {
            throw new ConcurrentNoteChangeException( event.noteId(), expectedVersion, e );
        }
    }

    @Override
    public NoteHistory loadEvents( UUID noteId, String owner ) {
        log.debug( "Loading events for note {}", noteId );

        var params = new MapSqlParameterSource()
                .addValue( "aggregateId", noteId )
                .addValue( "owner", owner );

        var stored = jdbcTemplate.query(
                "SELECT sequence_number, payload FROM note_events WHERE aggregate_id = :aggregateId AND owner = :owner ORDER BY sequence_number",
                params,
                ( rs, rowNum ) -> Map.entry( rs.getLong( "sequence_number" ), objectMapper.readValue( rs.getString( "payload" ), NoteEvent.class ) )
        );

        return new NoteHistory(
                stored.isEmpty() ? NoteHistory.NEW_NOTE : stored.getLast().getKey(),
                stored.stream().map( Map.Entry::getValue ).toList()
        );
    }

    @Override
    public List<StoredNoteEvent> loadUnpublished( int limit ) {
        log.debug( "Loading up to {} unpublished note events", limit );

        var params = new MapSqlParameterSource().addValue( "limit", limit );

        return jdbcTemplate.query(
                "SELECT id, payload FROM note_events WHERE published_at IS NULL ORDER BY id LIMIT :limit",
                params,
                ( rs, rowNum ) -> new StoredNoteEvent(
                        rs.getObject( "id", UUID.class ),
                        objectMapper.readValue( rs.getString( "payload" ), NoteEvent.class )
                )
        );
    }

    @Override
    public void markPublished( UUID eventId ) {
        log.debug( "Marking note event {} as published", eventId );

        var params = new MapSqlParameterSource()
                .addValue( "id", eventId )
                .addValue( "publishedAt", Instant.now().atOffset( ZoneOffset.UTC ) );

        jdbcTemplate.update( "UPDATE note_events SET published_at = :publishedAt WHERE id = :id", params );
    }

}
