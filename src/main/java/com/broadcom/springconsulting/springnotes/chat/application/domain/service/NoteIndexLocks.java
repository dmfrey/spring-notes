package com.broadcom.springconsulting.springnotes.chat.application.domain.service;

import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

// Serialises everything that changes one note's index entry, so "read the note, then write its
// entry" is atomic with respect to every other handler for the same note.
//
// Without it the listener's concurrency (each event is handled on its own thread) lets a stale
// write win: the handler for a note's creation reads the note, the note is then updated and its
// handler reads and writes the new content, and only then does the first handler finish its slow
// embedding call and overwrite the entry with what it read earlier. Re-reading current state does
// not prevent that on its own - the read and the write have to be one critical section. With the
// lock, whichever handler runs last also read last, so the entry converges on the newest state.
// For that the write must have committed before the lock is released, which is why the listener
// runs without a transaction (see NoteIndexEventListener): each index write is its own commit.
//
// Striped rather than one lock per note id: no map to clean up, and two unrelated notes only
// contend when their ids happen to hash alike. In-process only - like the rest of this
// feature's delivery guarantees it assumes a single replica (see the Modulith section of
// application.yml); with several, the lock would have to move into the database.
@Component
class NoteIndexLocks {

    private static final int STRIPES = 64;

    private final ReentrantLock[] locks = new ReentrantLock[STRIPES];

    NoteIndexLocks() {
        for ( int i = 0; i < STRIPES; i++ ) {
            locks[i] = new ReentrantLock();
        }
    }

    void runExclusively( UUID noteId, Runnable action ) {
        var lock = locks[Math.floorMod( noteId.hashCode(), STRIPES )];

        lock.lock();
        try {
            action.run();
        } finally {
            lock.unlock();
        }
    }

}
