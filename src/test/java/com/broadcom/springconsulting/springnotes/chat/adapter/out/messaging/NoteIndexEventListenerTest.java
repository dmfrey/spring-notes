package com.broadcom.springconsulting.springnotes.chat.adapter.out.messaging;

import com.broadcom.springconsulting.springnotes.chat.application.port.in.RemoveNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.RemoveNoteIndexUseCase.RemoveNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase.SyncNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ChecklistAction;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteType;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.ChecklistUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteDeleted;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteUpdated;
import com.github.f4b6a3.uuid.UuidCreator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

// The listener's whole job is to turn a message into "note X changed" or "note X is gone". What
// the event says the note's text is must play no part - that is what these tests pin.
@ExtendWith( MockitoExtension.class )
class NoteIndexEventListenerTest {

    static final String TEST_OWNER = "test-user-sub";

    @Mock
    SyncNoteIndexUseCase syncNoteIndexUseCase;

    @Mock
    RemoveNoteIndexUseCase removeNoteIndexUseCase;

    NoteIndexEventListener listener;

    @BeforeEach
    void setUp() {
        listener = new NoteIndexEventListener( syncNoteIndexUseCase, removeNoteIndexUseCase, JsonMapper.builder().build() );
    }

    @Test
    void onMessage_forNoteCreated_syncsTheNoteById() {

        var id = UuidCreator.getTimeOrderedEpoch();

        listener.onMessage( toBytes( new NoteCreated( id, TEST_OWNER, "Title", "Content", NoteType.TEXT, List.of(), Instant.now() ) ) );

        verify( syncNoteIndexUseCase ).execute( new SyncNoteIndexCommand( id ) );
        verifyNoInteractions( removeNoteIndexUseCase );

    }

    @Test
    void onMessage_forNoteUpdated_syncsTheNoteById() {

        var id = UuidCreator.getTimeOrderedEpoch();

        listener.onMessage( toBytes( new NoteUpdated( id, "New Title", "New content", Instant.now() ) ) );

        verify( syncNoteIndexUseCase ).execute( new SyncNoteIndexCommand( id ) );
        verifyNoInteractions( removeNoteIndexUseCase );

    }

    @Test
    void onMessage_forChecklistUpdated_syncsTheNoteById() {

        var id = UuidCreator.getTimeOrderedEpoch();

        listener.onMessage( toBytes( new ChecklistUpdated( id, ChecklistAction.ITEM_TOGGLED, UuidCreator.getTimeOrderedEpoch(), null, true, null, Instant.now() ) ) );

        verify( syncNoteIndexUseCase ).execute( new SyncNoteIndexCommand( id ) );
        verifyNoInteractions( removeNoteIndexUseCase );

    }

    @Test
    void onMessage_forNoteDeleted_removesTheIndexEntry() {

        var id = UuidCreator.getTimeOrderedEpoch();

        listener.onMessage( toBytes( new NoteDeleted( id, Instant.now() ) ) );

        verify( removeNoteIndexUseCase ).execute( new RemoveNoteIndexCommand( id ) );
        verifyNoInteractions( syncNoteIndexUseCase );

    }

    // Regression: the outbox publisher is at-least-once, so an old NoteCreated can arrive after a
    // newer NoteUpdated. The listener used to index the text inside the event, so that late
    // message put the old text back. Now both are the same instruction - "re-read note X" - and
    // neither carries text that could win, so the order and number of deliveries cannot matter.
    @Test
    void onMessage_aLateOrRepeatedEventCarriesNoTextThatCouldOverwriteNewerContent() {

        var id = UuidCreator.getTimeOrderedEpoch();
        var updated = new NoteUpdated( id, "Newest title", "Newest content", Instant.now() );
        var staleCreated = new NoteCreated( id, TEST_OWNER, "Old title", "Old content", NoteType.TEXT, List.of(), Instant.now().minusSeconds( 60 ) );

        listener.onMessage( toBytes( updated ) );
        listener.onMessage( toBytes( staleCreated ) );
        listener.onMessage( toBytes( staleCreated ) );

        verify( syncNoteIndexUseCase, times( 3 ) ).execute( new SyncNoteIndexCommand( id ) );
        verifyNoMoreInteractions( syncNoteIndexUseCase );
        verifyNoInteractions( removeNoteIndexUseCase );

    }

    private static byte[] toBytes( Object event ) {
        return JsonMapper.builder().build().writeValueAsString( event ).getBytes( StandardCharsets.UTF_8 );
    }

}
