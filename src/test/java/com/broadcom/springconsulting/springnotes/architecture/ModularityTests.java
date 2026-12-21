package com.broadcom.springconsulting.springnotes.architecture;

import com.broadcom.springconsulting.springnotes.SpringNotesApplication;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.NoteDetails;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.ChecklistUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteCreated;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteDeleted;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteEvent;
import com.broadcom.springconsulting.springnotes.notes.application.domain.model.event.NoteUpdated;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadAllNoteDetailsUseCase;
import com.broadcom.springconsulting.springnotes.notes.application.port.in.LoadNoteDetailsUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

// The module-level half of the architecture rules (ArchitectureTest holds the hexagon half that
// applies inside each module). The modules are the direct sub-packages of the application's root
// package: notes, chat and the cross-cutting configuration package.
//
// verify() is the rule that matters: it fails on a dependency cycle between modules, on a module
// using a type another module has not published in a named interface, and on a dependency outside
// a module's declared allowedDependencies. The other tests pin down the intended shape so that
// widening a module's surface or adding a dependency is a deliberate edit to a test, not a side
// effect - verify() alone would accept a new module that happens to be wired correctly.
class ModularityTests {

    static final ApplicationModules MODULES = ApplicationModules.of( SpringNotesApplication.class );

    @Test
    void modulesAreVerified() {

        MODULES.verify();

    }

    @Test
    void theApplicationConsistsOfExactlyTheExpectedModules() {

        assertThat( MODULES.stream().map( ApplicationModule::getIdentifier ).map( Object::toString ) )
                .containsExactlyInAnyOrder( "notes", "chat", "configuration" );

    }

    @Test
    void notesDependsOnNoOtherModule() {

        assertThat( module( "notes" ).getDirectDependencies( MODULES ).isEmpty() )
                .as( "notes must stay unaware that chat (or anything else) exists" )
                .isTrue();

    }

    @Test
    void configurationDependsOnNoFeatureModule() {

        assertThat( module( "configuration" ).getDirectDependencies( MODULES ).isEmpty() )
                .as( "root configuration is cross-cutting only - feature wiring belongs in each feature's own configuration package" )
                .isTrue();

    }

    @Test
    void chatDependsOnNotesAndNothingElse() {

        var dependencies = module( "chat" ).getDirectDependencies( MODULES );

        assertThat( dependencies.uniqueModules().map( module -> module.getIdentifier().toString() ) )
                .containsExactly( "notes" );

    }

    @Test
    void notesPublishesItsEventsAndItsReadApi() {

        var notes = module( "notes" );

        assertThat( namedInterfaceTypes( notes, "events" ) )
                .contains( NoteEvent.class, NoteCreated.class, NoteUpdated.class, NoteDeleted.class, ChecklistUpdated.class );

        assertThat( namedInterfaceTypes( notes, "api" ) )
                .contains( LoadNoteDetailsUseCase.class, LoadAllNoteDetailsUseCase.class, NoteDetails.class );

    }

    @Test
    void notesDoesNotPublishItsOwnerScopedUseCasesOrItsAggregate() {

        var published = namedInterfaceTypes( module( "notes" ), "api" );

        assertThat( published.stream().map( Class::getSimpleName ) )
                .as( "only the read use cases meant for other modules are in the api named interface" )
                .doesNotContain( "CreateNoteUseCase", "UpdateNoteUseCase", "DeleteNoteUseCase", "LoadNotesUseCase", "NoteAggregate" );

    }

    // Not an assertion: renders the module diagram and one canvas per module into
    // build/spring-modulith-docs, so the documentation can never drift from the code.
    @Test
    void writesModuleDocumentation() {

        new Documenter( MODULES ).writeDocumentation();

    }

    private static ApplicationModule module( String name ) {
        return MODULES.getModuleByName( name ).orElseThrow();
    }

    private static Set<Class<?>> namedInterfaceTypes( ApplicationModule module, String name ) {
        return module.getNamedInterfaces().getByName( name ).orElseThrow()
                .asJavaClasses().map( javaClass -> (Class<?>) javaClass.reflect() ).collect( Collectors.toSet() );
    }

}
