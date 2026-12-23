package com.broadcom.springconsulting.springnotes.chat.application.domain.service;

import com.broadcom.springconsulting.springnotes.chat.application.port.in.SyncNoteIndexUseCase.SyncNoteIndexCommand;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.IndexNotePort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadNoteSourcePort;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.LoadNoteSourcePort.NoteSource;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.RemoveNoteIndexPort;
import com.github.f4b6a3.uuid.UuidCreator;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

// Regression test for a real defect found by the native smoke test: a note's creation handler read
// the note, the note was updated and its handler wrote the new content, and then the creation
// handler's slow write landed last and put the old content back. The two handlers must not
// interleave their read-then-write for the same note.
class NoteIndexLocksTest {

    @Test
    void handlersForTheSameNoteNeverRunTheirReadAndWriteAtTheSameTime() throws Exception {

        var noteId = UuidCreator.getTimeOrderedEpoch();
        var running = new AtomicInteger();
        var maxRunning = new AtomicInteger();
        var writes = new ArrayList<String>();

        // Reading hands back the content as of the read; writing is slow, which is when the old
        // handler used to be overtaken.
        var contentByRead = new AtomicInteger();
        LoadNoteSourcePort source = new LoadNoteSourcePort() {
            @Override
            public Optional<NoteSource> loadNote( UUID id ) {
                var now = running.incrementAndGet();
                maxRunning.accumulateAndGet( now, Math::max );
                return Optional.of( new NoteSource( id, "owner", "title", "content-as-of-read-" + contentByRead.incrementAndGet() ) );
            }

            @Override
            public List<NoteSource> loadNotes( UUID after, int limit ) {
                return List.of();
            }
        };
        IndexNotePort index = ( id, owner, title, content ) -> {
            try {
                Thread.sleep( 50 );
            } catch ( InterruptedException e ) {
                Thread.currentThread().interrupt();
            }
            synchronized ( writes ) {
                writes.add( content );
            }
            running.decrementAndGet();
        };
        RemoveNoteIndexPort remove = id -> { };

        var service = new SyncNoteIndexService( source, index, remove, new NoteIndexLocks() );

        var threads = 8;
        var start = new CountDownLatch( 1 );
        try ( var pool = Executors.newFixedThreadPool( threads ) ) {
            for ( int i = 0; i < threads; i++ ) {
                pool.submit( () -> {
                    start.await();
                    service.execute( new SyncNoteIndexCommand( noteId ) );
                    return null;
                } );
            }
            start.countDown();
            pool.shutdown();
            assertThat( pool.awaitTermination( 30, TimeUnit.SECONDS ) ).isTrue();
        }

        assertThat( maxRunning.get() ).as( "read-then-write sections for one note must not overlap" ).isEqualTo( 1 );
        // Serialised, so the reads happen in the same order as the writes: the last write is the
        // last read, i.e. the newest state.
        assertThat( writes ).containsExactlyElementsOf(
                java.util.stream.IntStream.rangeClosed( 1, threads ).mapToObj( i -> "content-as-of-read-" + i ).toList() );

    }

}
