package com.broadcom.springconsulting.springnotes.notes.application.domain.service;

import com.broadcom.springconsulting.springnotes.notes.application.domain.model.ConcurrentNoteChangeException;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NoteChangeRetrierTest {

    final AtomicInteger transactions = new AtomicInteger();
    final AtomicInteger attempts = new AtomicInteger();
    final NoteChangeRetrier retrier = new NoteChangeRetrier( new CountingTransactions() );

    @Test
    void execute_withoutConflict_runsOnce() {

        assertThat( retrier.execute( attempts::incrementAndGet ) ).isEqualTo( 1 );
        assertThat( transactions ).hasValue( 1 );

    }

    @Test
    void execute_afterAConflict_startsOverInANewTransaction() {

        var result = retrier.execute( () -> {
            if ( attempts.incrementAndGet() == 1 ) throw conflict();
            return "stored";
        } );

        assertThat( result ).isEqualTo( "stored" );
        assertThat( transactions ).hasValue( 2 );

    }

    @Test
    void execute_whenEveryAttemptConflicts_givesUpWithTheConflict() {

        assertThatThrownBy( () -> retrier.execute( () -> {
            attempts.incrementAndGet();
            throw conflict();
        } ) ).isInstanceOf( ConcurrentNoteChangeException.class );

        assertThat( attempts ).hasValue( NoteChangeRetrier.MAX_ATTEMPTS );

    }

    @Test
    void execute_onAnyOtherFailure_doesNotRetry() {

        assertThatThrownBy( () -> retrier.execute( () -> {
            attempts.incrementAndGet();
            throw new IllegalArgumentException( "refused" );
        } ) ).isInstanceOf( IllegalArgumentException.class );

        assertThat( attempts ).hasValue( 1 );

    }

    private static ConcurrentNoteChangeException conflict() {
        return new ConcurrentNoteChangeException( UUID.randomUUID(), 1, null );
    }

    class CountingTransactions implements TransactionOperations {

        @Override
        public <T> T execute( TransactionCallback<T> action ) {
            transactions.incrementAndGet();
            return TransactionOperations.withoutTransaction().execute( action );
        }

    }

}
