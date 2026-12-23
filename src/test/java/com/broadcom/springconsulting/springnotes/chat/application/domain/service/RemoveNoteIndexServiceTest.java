package com.broadcom.springconsulting.springnotes.chat.application.domain.service;

import com.broadcom.springconsulting.springnotes.chat.application.port.in.RemoveNoteIndexUseCase.RemoveNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.RemoveNoteIndexPort;
import com.github.f4b6a3.uuid.UuidCreator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;

@ExtendWith( MockitoExtension.class )
class RemoveNoteIndexServiceTest {

    @Mock
    RemoveNoteIndexPort removeNoteIndexPort;

    @Test
    void execute_delegatesToPort() {

        var id = UuidCreator.getTimeOrderedEpoch();

        new RemoveNoteIndexService( removeNoteIndexPort, new NoteIndexLocks() ).execute( new RemoveNoteIndexCommand( id ) );

        verify( removeNoteIndexPort ).remove( id );

    }

}
