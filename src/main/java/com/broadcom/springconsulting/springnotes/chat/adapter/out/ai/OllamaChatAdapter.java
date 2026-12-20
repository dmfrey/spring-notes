package com.broadcom.springconsulting.springnotes.chat.adapter.out.ai;

import com.broadcom.springconsulting.springnotes.chat.application.domain.model.RetrievedNote;
import com.broadcom.springconsulting.springnotes.chat.application.port.out.GenerateChatResponsePort;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.ai.session.compaction.TurnCountTrigger;
import org.springframework.ai.session.compaction.WindowCompactionStrategy;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.util.List;
import java.util.stream.Collectors;

@Component
class OllamaChatAdapter implements GenerateChatResponsePort {

    private static final Logger log = LoggerFactory.getLogger( OllamaChatAdapter.class );

    private static final String SYSTEM_PROMPT_TEMPLATE = """
            You are a helpful assistant that answers questions about the user's own notes.
            Answer only using the note excerpts provided below - if they don't contain the
            answer, say you don't know rather than guessing. Never mention or imply notes
            belonging to anyone other than the current user; you have only ever been given
            their notes.

            Notes:
            %s
            """;

    // Conversation history is capped so a long-running chat can't grow the prompt without bound:
    // once a session reaches COMPACT_AT_TURNS turns, the prompt is built from only the most recent
    // KEEP_TURNS. Older events stay in the stored session (the log is append-only) - only the view
    // sent to the model shrinks. (The previous ChatMemory setup capped at 20 messages = 10 turns.)
    private static final int COMPACT_AT_TURNS = 20;
    private static final int KEEP_TURNS = 10;

    private final ChatClient chatClient;
    private final SessionService sessionService;
    private final DistributionSummary conversationLengthSummary;

    OllamaChatAdapter( ChatClient.Builder chatClientBuilder, SessionService sessionService, MeterRegistry meterRegistry ) {
        this.sessionService = sessionService;

        // Same native-image AOT hazard as the old MessageChatMemoryAdvisor: a builder that resolves
        // its default scheduler during AOT bean instantiation can fail only in the native image
        // ("scheduler cannot be null" - see CLAUDE.md). Supplying one explicitly sidesteps it.
        var sessionAdvisors = SessionAdvisors.builder( sessionService )
                .scheduler( Schedulers.boundedElastic() )
                .compaction( new TurnCountTrigger( COMPACT_AT_TURNS ), WindowCompactionStrategy.builder().lastTurns( KEEP_TURNS ).build() )
                .build();

        this.chatClient = chatClientBuilder
                .defaultAdvisors( sessionAdvisors )
                .build();

        this.conversationLengthSummary = DistributionSummary.builder( "chat.conversation.length" )
                .description( "Number of messages already in a conversation's memory when a chat request arrives" )
                .baseUnit( "messages" )
                // Without this, only count/sum/max get published - no buckets to run
                // histogram_quantile() against for a p50/p95 panel.
                .publishPercentileHistogram()
                .register( meterRegistry );
    }

    @Override
    public Flux<String> generate( String owner, String message, List<RetrievedNote> context ) {
        log.debug( "Generating chat response for owner {}", owner );

        // A small extra read purely for the metric - the session advisor makes an equivalent read
        // internally to build the prompt, but doesn't expose the count itself. A first-ever chat has
        // no session yet (the advisor creates it), which counts as zero messages.
        conversationLengthSummary.record( messageCount( owner ) );

        var notesBlock = context.isEmpty()
                ? "(none found)"
                : context.stream()
                        .map( note -> "- %s: %s".formatted( note.title(), note.content() ) )
                        .collect( Collectors.joining( "\n" ) );

        return chatClient.prompt()
                .system( SYSTEM_PROMPT_TEMPLATE.formatted( notesBlock ) )
                .user( message )
                .advisors( SessionAdvisors.session( owner ) )
                .stream()
                .content();
    }

    private int messageCount( String owner ) {
        return sessionService.findById( owner ) == null ? 0 : sessionService.getActiveMessages( owner ).size();
    }

}
