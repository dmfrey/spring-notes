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
// every architecture check stayed green. This is the blunt backstop - it scans the production
// sources for SQL that names another module's tables.
//
// A tripwire for the obvious mistake, not a proof: it cannot see a table name assembled at
// runtime, a name held in a constant on another line, or SQL loaded from a resource file. It
// strips comments first (so prose like "reads from notes" is fine), then matches case-insensitively
// across the whole file, so a keyword and its table on different lines, lower-case SQL and
// schema-qualified names (public.notes) are all caught. Its own self-test below keeps those
// promises honest.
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

    // The matcher itself: each of these must be detected, or the three tests above are weaker than they look.
    @Test
    void theMatcherCatchesTheWaysSqlActuallyGetWritten() {

        var pattern = pattern( "notes" );

        assertThat( List.of(
                "\"SELECT * FROM notes WHERE id = :id\"",
                "\"select * from notes\"",
                "\"\"\"\n    SELECT n.id\n    FROM\n        notes n\n    \"\"\"",
                "\"SELECT * FROM public.notes\"",
                "\"SELECT * FROM \\\"notes\\\"\"",
                "\"SELECT * FROM chat_stuff c JOIN notes n ON n.id = c.id\"",
                "\"INSERT INTO notes (id) VALUES (1)\"",
                "\"UPDATE notes SET title = 'x'\"",
                "\"DELETE FROM notes\"",
                "\"TRUNCATE notes\"",
                "\"TRUNCATE TABLE notes\"",
                "\"ALTER TABLE notes ADD COLUMN x int\"",
                "\"DROP TABLE IF EXISTS notes\""
        ) ).allSatisfy( sql -> assertThat( pattern.matcher( stripComments( sql ) ).find() ).as( sql ).isTrue() );

    }

    @Test
    void theMatcherIgnoresProseAndLookalikeNames() {

        var pattern = pattern( "notes" );

        assertThat( List.of(
                "// reads from notes, never the table",
                "/* chat must not UPDATE notes directly */",
                "\"SELECT * FROM note_events_archive\"",
                "\"SELECT * FROM my_notes\"",
                "\"SELECT * FROM notes_backup\""
        ) ).allSatisfy( text -> assertThat( pattern.matcher( stripComments( text ) ).find() ).as( text ).isFalse() );

    }

    private static Pattern pattern( String... tables ) {
        return Pattern.compile(
                "\\b(?:from|join|into|update|truncate(?:\\s+table)?|alter\\s+table|drop\\s+table(?:\\s+if\\s+exists)?|table)\\s+(?:only\\s+)?(?:\\w+\\.)?\\\\?\"?(?:" + String.join( "|", tables ) + ")\\b(?!\\w)",
                Pattern.CASE_INSENSITIVE );
    }

    private static String stripComments( String source ) {
        return source.replaceAll( "(?s)/\\*.*?\\*/", " " ).replaceAll( "(?m)^\\s*//.*$", " " ).replaceAll( "(?m)(?<=\\s)//.*$", " " );
    }

    private static List<String> sqlAgainst( String module, String... tables ) throws IOException {
        var pattern = pattern( tables );

        try ( Stream<Path> files = Files.walk( MAIN_SOURCES.resolve( module ) ) ) {
            return files.filter( file -> file.toString().endsWith( ".java" ) )
                    .filter( file -> pattern.matcher( stripComments( read( file ) ) ).find() )
                    .map( Path::toString )
                    .toList();
        }
    }

    private static String read( Path file ) {
        try {
            return Files.readString( file );
        } catch ( IOException e ) {
            throw new IllegalStateException( "Could not read " + file, e );
        }
    }

}
