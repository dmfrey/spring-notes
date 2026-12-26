package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ConcurrentNoteChangeException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.util.function.Supplier;

// Runs a whole load-decide-append-project sequence in a transaction, and starts over when someone
// else changed the note in between. Rapid changes to one note (double-tapping a checkbox, two tabs
// open) are normal use, so they should not surface as errors.
//
// The transaction is opened here, inside the loop, rather than with @Transactional on the service:
// Postgres refuses every statement in a transaction after one has failed, so a retry only works in
// a new one. For the same reason, never call this from code that is already in a transaction.
@Component
class NoteChangeRetrier {

    static final int MAX_ATTEMPTS = 3;

    private final TransactionOperations transactionOperations;

    NoteChangeRetrier( TransactionOperations transactionOperations ) {
        this.transactionOperations = transactionOperations;
    }

    <T> T execute( Supplier<T> change ) {
        for ( int attempt = 1; ; attempt++ ) {
            try {
                return transactionOperations.execute( status -> change.get() );
            } catch ( ConcurrentNoteChangeException e ) {
                if ( attempt == MAX_ATTEMPTS ) {
                    throw e;
                }
            }
        }
    }

}
