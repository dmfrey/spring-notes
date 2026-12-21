package com.broadcom.springconsulting.springnotes.configuration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.modulith.events.AbandonPolicy;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Cross-cutting plumbing for the module-to-module events recorded in Spring Modulith's event
 * publication registry ({@code event_publication}). Every {@code @ApplicationModuleListener} in
 * the application relies on it, so it belongs to no one module.
 *
 * <p>{@code @EnableAsync} is what makes those listeners asynchronous - without it they run on the
 * publisher's thread, inside the HTTP request that created the note.
 */
@Configuration
@EnableAsync
@EnableScheduling
public class EventPublicationConfiguration {

    /**
     * A listener that throws leaves its publication {@code FAILED}; nothing retries it until this
     * does. Together with {@code spring.modulith.events.republish-outstanding-events-on-restart}
     * (publications interrupted mid-flight by a crash) this gives the at-least-once delivery the
     * RabbitMQ consumer it replaced got from redelivery. Listeners must therefore be idempotent.
     * One minute of minimum age keeps a retry from racing the first attempt.
     */
    // Gives up on a publication after this many failed deliveries instead of retrying every minute
    // forever (a note that can never be indexed would otherwise log an error per minute for good).
    // Abandoned publications stay in event_publication with status ABANDONED for inspection; purge
    // them through AbandonedEventPublications once understood.
    static final int MAX_DELIVERY_ATTEMPTS = 10;

    @Bean
    AbandonPolicy abandonAfterRepeatedFailures() {
        return publication -> publication.getCompletionAttempts() >= MAX_DELIVERY_ATTEMPTS
                ? AbandonPolicy.Decision.ABANDON
                : AbandonPolicy.Decision.DEFAULT;
    }

    @Component
    static class FailedPublicationResubmitter {

        private static final Logger log = LoggerFactory.getLogger( FailedPublicationResubmitter.class );

        private final FailedEventPublications failedEventPublications;

        FailedPublicationResubmitter( FailedEventPublications failedEventPublications ) {
            this.failedEventPublications = failedEventPublications;
        }

        @Scheduled( fixedDelay = 60_000 )
        void resubmitFailedPublications() {
            log.debug( "Resubmitting failed event publications" );

            failedEventPublications.resubmit( ResubmissionOptions.defaults().withMinAge( Duration.ofMinutes( 1 ) ) );
        }

    }

}
