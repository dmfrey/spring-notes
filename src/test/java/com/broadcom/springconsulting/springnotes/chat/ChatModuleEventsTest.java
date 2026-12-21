package com.broadcom.springconsulting.springnotes.chat;

import com.broadcom.springconsulting.springnotes.DataTestcontainersConfiguration;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.RemoveNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.RemoveNoteIndexUseCase.RemoveNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase.SyncNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteDeleted;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadAllNoteDetailsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNoteDetailsUseCase;
import com.github.f4b6a3.uuid.UuidCreator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

// The chat module on its own: notes' events arrive as Spring Modulith publications and must reach
// the right use case, and a listener that fails must leave a publication that can be resubmitted.
// The use cases are mocked - this is about delivery, not indexing (the index itself is covered by
// ChatIndexingAndRetrievalIntegrationTest and NotesToChatEventFlowIntegrationTest). The two notes
// use cases are mocked because the notes module's beans are not part of this module's context.
// extraIncludes: the REST adapters of both modules declare API versions, which only the root
// configuration module's WebConfiguration knows how to resolve - a standalone module context
// without it cannot even build its request mappings. The same module also brings @EnableAsync,
// the failed-publication resubmitter and security, so a JwtDecoder is mocked as in the full tests.
@ApplicationModuleTest( extraIncludes = "configuration" )
@Import( DataTestcontainersConfiguration.class )
class ChatModuleEventsTest {

    @MockitoBean
    JwtDecoder jwtDecoder;

    @MockitoBean
    SyncNoteIndexUseCase syncNoteIndexUseCase;

    @MockitoBean
    RemoveNoteIndexUseCase removeNoteIndexUseCase;

    @MockitoBean
    LoadNoteDetailsUseCase loadNoteDetailsUseCase;

    @MockitoBean
    LoadAllNoteDetailsUseCase loadAllNoteDetailsUseCase;

    @Autowired
    FailedEventPublications failedEventPublications;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void aNoteCreatedEventSyncsTheNoteIntoTheIndex( Scenario scenario ) {

        var id = UuidCreator.getTimeOrderedEpoch();

        scenario.publish( new NoteCreated( id, "owner", "Title", "Content", NoteType.TEXT, List.of(), Instant.now() ) )
                .andWaitForStateChange( () -> mockingDetails( syncNoteIndexUseCase ).getInvocations().size(), count -> count > 0 )
                .andVerify( count -> verify( syncNoteIndexUseCase ).execute( new SyncNoteIndexCommand( id ) ) );

    }

    @Test
    void aNoteDeletedEventRemovesTheNoteFromTheIndex( Scenario scenario ) {

        var id = UuidCreator.getTimeOrderedEpoch();

        scenario.publish( new NoteDeleted( id, Instant.now() ) )
                .andWaitForStateChange( () -> mockingDetails( removeNoteIndexUseCase ).getInvocations().size(), count -> count > 0 )
                .andVerify( count -> verify( removeNoteIndexUseCase ).execute( new RemoveNoteIndexCommand( id ) ) );

    }

    @Test
    void aListenerThatFailsLeavesAFailedPublicationThatResubmissionRedelivers( Scenario scenario ) {

        var id = UuidCreator.getTimeOrderedEpoch();
        doThrow( new IllegalStateException( "embedding model unavailable" ) ).doNothing().when( removeNoteIndexUseCase ).execute( any() );

        scenario.publish( new NoteDeleted( id, Instant.now() ) )
                .andWaitForStateChange( () -> mockingDetails( removeNoteIndexUseCase ).getInvocations().size(), count -> count > 0 )
                .andVerify( count -> { } );

        await().atMost( Duration.ofSeconds( 30 ) ).untilAsserted( () -> assertThat( failedPublications( id ) ).isEqualTo( 1 ) );

        failedEventPublications.resubmit( ResubmissionOptions.defaults() );

        await().atMost( Duration.ofSeconds( 30 ) ).untilAsserted( () -> {
            verify( removeNoteIndexUseCase, times( 2 ) ).execute( new RemoveNoteIndexCommand( id ) );
            assertThat( failedPublications( id ) ).isZero();
        } );

    }

    private int failedPublications( java.util.UUID noteId ) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM event_publication WHERE status = 'FAILED' AND serialized_event LIKE ?",
                Integer.class, "%" + noteId + "%" );
    }

}
