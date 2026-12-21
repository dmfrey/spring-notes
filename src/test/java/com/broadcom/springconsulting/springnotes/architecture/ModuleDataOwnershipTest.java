package com.broadcom.springconsulting.springnotes.architecture;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Spring Modulith and ArchUnit analyse types, so a module reaching into another module's *tables*
// is invisible to both: chat's index adapter used to read the notes table with plain JDBC and
// every architecture check stayed green. This is the blunt backstop - it greps the production
// sources for SQL that names another module's tables. It can't be fooled by a type dependency, but
// it can be fooled by a table name assembled at runtime; treat it as a tripwire for the obvious
// mistake, not a proof. The real fix for "I need something from notes" is a use case in notes'
// published api.
//
// Case-sensitive on purpose: the SQL in this codebase is upper-case keywords, and prose in
// comments ("read from notes") must not trip it.
class ModuleDataOwnershipTest {

    static final Path MAIN_SOURCES = Path.of( "src/main/java/com/broadcom/springconsulting/springnotes" );

    @Test
    void chatDoesNotQueryTablesOwnedByNotes() throws IOException {

        assertThat( sqlAgainst( "chat", "notes", "note_events" ) )
                .as( "chat must ask the notes module (its api named interface), never read its tables" )
                .isEmpty();

    }

    @Test
    void notesDoesNotQueryTablesOwnedByChat() throws IOException {

        assertThat( sqlAgainst( "notes", "vector_store", "AI_SESSION", "AI_SESSION_INDEX", "AI_SESSION_EVENT", "SPRING_AI_CHAT_MEMORY" ) )
                .as( "notes must not touch chat's vector store or conversation memory" )
                .isEmpty();

    }

    @Test
    void theRegistryTableIsOnlyTouchedByTheFrameworkNotApplicationCode() throws IOException {

        assertThat( sqlAgainst( "", "event_publication" ) )
                .as( "event_publication belongs to Spring Modulith; use CompletedEventPublications / FailedEventPublications, not SQL" )
                .isEmpty();

    }

    private static List<String> sqlAgainst( String module, String... tables ) throws IOException {
        var sql = Pattern.compile( "\\b(FROM|JOIN|INTO|UPDATE)\\s+(" + String.join( "|", tables ) + ")\\b" );

        try ( Stream<Path> files = Files.walk( MAIN_SOURCES.resolve( module ) ) ) {
            return files.filter( file -> file.toString().endsWith( ".java" ) )
                    .flatMap( file -> offendingLines( file, sql ) )
                    .toList();
        }
    }

    private static Stream<String> offendingLines( Path file, Pattern sql ) {
        try {
            var lines = Files.readAllLines( file );

            return Stream.iterate( 0, i -> i < lines.size(), i -> i + 1 )
                    .filter( i -> sql.matcher( lines.get( i ) ).find() )
                    .map( i -> file + ":" + ( i + 1 ) + ": " + lines.get( i ).strip() );
        } catch ( IOException e ) {
            throw new IllegalStateException( "Could not read " + file, e );
        }
    }

}
