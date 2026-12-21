package com.broadcom.springconsulting.springnotes.chat.adapter.in.event;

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

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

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
        listener = new NoteIndexEventListener( syncNoteIndexUseCase, removeNoteIndexUseCase );
    }

    @Test
    void on_forNoteCreated_syncsTheNote() {

        var id = UuidCreator.getTimeOrderedEpoch();

        listener.on( new NoteCreated( id, TEST_OWNER, "Title", "Content", NoteType.TEXT, List.of(), Instant.now() ) );

        verify( syncNoteIndexUseCase ).execute( new SyncNoteIndexCommand( id ) );
        verifyNoInteractions( removeNoteIndexUseCase );

    }

    @Test
    void on_forNoteUpdated_syncsTheNote() {

        var id = UuidCreator.getTimeOrderedEpoch();

        listener.on( new NoteUpdated( id, "New Title", "New content", Instant.now() ) );

        verify( syncNoteIndexUseCase ).execute( new SyncNoteIndexCommand( id ) );
        verifyNoInteractions( removeNoteIndexUseCase );

    }

    @Test
    void on_forChecklistUpdated_syncsTheNote() {

        var id = UuidCreator.getTimeOrderedEpoch();

        listener.on( new ChecklistUpdated( id, ChecklistAction.ITEM_TOGGLED, UuidCreator.getTimeOrderedEpoch(), null, true, null, Instant.now() ) );

        verify( syncNoteIndexUseCase ).execute( new SyncNoteIndexCommand( id ) );
        verifyNoInteractions( removeNoteIndexUseCase );

    }

    @Test
    void on_forNoteDeleted_removesTheIndexEntryWithoutReadingTheNote() {

        var id = UuidCreator.getTimeOrderedEpoch();

        listener.on( new NoteDeleted( id, Instant.now() ) );

        verify( removeNoteIndexUseCase ).execute( new RemoveNoteIndexCommand( id ) );
        verifyNoMoreInteractions( removeNoteIndexUseCase );
        verifyNoInteractions( syncNoteIndexUseCase );

    }

}
