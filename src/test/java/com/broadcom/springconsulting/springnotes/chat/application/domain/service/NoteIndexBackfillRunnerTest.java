package com.broadcom.springconsulting.springnotes.chat.application.domain.service;

import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase;
import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase.SyncNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadIndexedNoteIdsPort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadNoteSourcePort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadNoteSourcePort.NoteSource;
import com.github.f4b6a3.uuid.UuidCreator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith( MockitoExtension.class )
class NoteIndexBackfillRunnerTest {

    static final String TEST_OWNER = "test-user-sub";

    @Mock
    LoadNoteSourcePort loadNoteSourcePort;

    @Mock
    LoadIndexedNoteIdsPort loadIndexedNoteIdsPort;

    @Mock
    SyncNoteIndexUseCase syncNoteIndexUseCase;

    NoteIndexBackfillRunner runner;

    @BeforeEach
    void setUp() {
        runner = new NoteIndexBackfillRunner( loadNoteSourcePort, loadIndexedNoteIdsPort, syncNoteIndexUseCase );
    }

    @Test
    void run_withNoNotes_doesNothing() {

        when( loadNoteSourcePort.loadNotes( isNull(), anyInt() ) ).thenReturn( List.of() );

        runner.run( new DefaultApplicationArguments() );

        verifyNoInteractions( loadIndexedNoteIdsPort, syncNoteIndexUseCase );

    }

    @Test
    void run_indexesOnlyTheNotesThatAreNotIndexedYet() {

        var indexed = note( "Indexed" );
        var missing = note( "Missing" );
        when( loadNoteSourcePort.loadNotes( isNull(), anyInt() ) ).thenReturn( List.of( indexed, missing ) );
        when( loadIndexedNoteIdsPort.loadIndexedIds( List.of( indexed.id(), missing.id() ) ) ).thenReturn( Set.of( indexed.id() ) );

        runner.run( new DefaultApplicationArguments() );

        // by id only - the use case re-reads the note itself, so a page read earlier can't write stale text
        verify( syncNoteIndexUseCase ).execute( new SyncNoteIndexCommand( missing.id() ) );
        verify( syncNoteIndexUseCase, never() ).execute( new SyncNoteIndexCommand( indexed.id() ) );

    }

    @Test
    void run_pagesUntilAShortPageComesBack() {

        var firstPage = new ArrayList<NoteSource>();
        for ( int i = 0; i < NoteIndexBackfillRunner.PAGE_SIZE; i++ ) {
            firstPage.add( note( "Note " + i ) );
        }
        var lastOfFirstPage = firstPage.getLast();
        var secondPage = List.of( note( "Straggler" ) );

        when( loadNoteSourcePort.loadNotes( isNull(), eq( NoteIndexBackfillRunner.PAGE_SIZE ) ) ).thenReturn( firstPage );
        when( loadNoteSourcePort.loadNotes( lastOfFirstPage.id(), NoteIndexBackfillRunner.PAGE_SIZE ) ).thenReturn( secondPage );
        when( loadIndexedNoteIdsPort.loadIndexedIds( firstPage.stream().map( NoteSource::id ).toList() ) ).thenReturn( Set.of( firstPage.stream().map( NoteSource::id ).toArray( UUID[]::new ) ) );
        when( loadIndexedNoteIdsPort.loadIndexedIds( List.of( secondPage.getFirst().id() ) ) ).thenReturn( Set.of() );

        runner.run( new DefaultApplicationArguments() );

        verify( syncNoteIndexUseCase ).execute( new SyncNoteIndexCommand( secondPage.getFirst().id() ) );
        verify( loadNoteSourcePort, never() ).loadNotes( secondPage.getFirst().id(), NoteIndexBackfillRunner.PAGE_SIZE );

    }

    @Test
    void run_whenTheLastPageIsFull_stopsAtTheEmptyPageAfterIt() {

        var fullPage = new ArrayList<NoteSource>();
        for ( int i = 0; i < NoteIndexBackfillRunner.PAGE_SIZE; i++ ) {
            fullPage.add( note( "Note " + i ) );
        }
        var ids = fullPage.stream().map( NoteSource::id ).toList();

        when( loadNoteSourcePort.loadNotes( isNull(), eq( NoteIndexBackfillRunner.PAGE_SIZE ) ) ).thenReturn( fullPage );
        when( loadNoteSourcePort.loadNotes( ids.getLast(), NoteIndexBackfillRunner.PAGE_SIZE ) ).thenReturn( List.of() );
        when( loadIndexedNoteIdsPort.loadIndexedIds( ids ) ).thenReturn( Set.copyOf( ids ) );

        runner.run( new DefaultApplicationArguments() );

        verify( loadNoteSourcePort ).loadNotes( ids.getLast(), NoteIndexBackfillRunner.PAGE_SIZE );
        verifyNoInteractions( syncNoteIndexUseCase );

    }

    private static NoteSource note( String title ) {
        return new NoteSource( UuidCreator.getTimeOrderedEpoch(), TEST_OWNER, title, title + " content" );
    }

}
