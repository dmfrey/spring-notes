package com.broadcom.springconsulting.springnotes.configuration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aot.hint.ExecutableMode;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.context.event.ApplicationListenerMethodAdapter;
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
@ImportRuntimeHints( EventPublicationConfiguration.ModulithRuntimeHints.class )
public class EventPublicationConfiguration {

    /**
     * Spring Modulith decides whether a transactional listener belongs in the registry by calling
     * {@code ApplicationListenerMethodAdapter.getTargetMethod()} reflectively
     * ({@code EventListenerMethodMetadata}), once per published event. GraalVM's default metadata
     * does not cover that method, so in the native image the first note written threw
     * {@code MissingReflectionRegistrationError} and the request failed with a 500 - on the JVM
     * it works, and a boot-only check never publishes an event. Same failure class as
     * {@code NoteEventRuntimeHints} / {@code LiquibaseConfiguration.ChangeRuntimeHints}.
     */
    static class ModulithRuntimeHints implements RuntimeHintsRegistrar {

        @Override
        public void registerHints( RuntimeHints hints, ClassLoader classLoader ) {
            try {
                hints.reflection().registerMethod(
                        ApplicationListenerMethodAdapter.class.getMethod( "getTargetMethod" ),
                        ExecutableMode.INVOKE );
            } catch ( NoSuchMethodException e ) {
                throw new IllegalStateException( "Spring Modulith's reflective lookup target is gone - re-check EventListenerMethodMetadata", e );
            }
        }

    }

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
