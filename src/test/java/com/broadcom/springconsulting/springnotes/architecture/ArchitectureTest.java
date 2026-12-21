package com.broadcom.springconsulting.springnotes.architecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// Encodes the hexagonal architecture conventions documented in CLAUDE.md ("Architecture" /
// "Conventions" sections) as executable rules, so a violation is caught in this build rather
// than discovered later. A failure here means either a change violates those conventions, or
// the conventions themselves deliberately changed and CLAUDE.md needs updating to match -
// either way it should be a conscious decision, not drift.
@AnalyzeClasses(
        packages = "com.broadcom.springconsulting.springnotes",
        importOptions = ImportOption.DoNotIncludeTests.class
)
class ArchitectureTest {

    // Build-generated classes (Spring CGLIB proxies for @Transactional beans, Spring Data AOT
    // accessor/instantiator classes) land in the same output directory as hand-written source
    // and get swept into the same classpath scan. They're always public regardless of what the
    // real class looks like, so the visibility rules below need to ignore them - their naming
    // (a "$$" or "__" marker Java identifiers can't otherwise contain) is how ArchUnit itself
    // tells them apart from top-level classes that just happen to share a package.
    private static final DescribedPredicate<JavaClass> ARE_BUILD_GENERATED =
            DescribedPredicate.describe(
                    "are build-generated (CGLIB proxy or Spring Data AOT accessor)",
                    javaClass -> javaClass.getName().contains( "$$" ) || javaClass.getName().contains( "__" )
            );

    @ArchTest
    static final ArchRule domain_must_not_depend_on_adapters =
            noClasses().that().resideInAPackage( "..application.domain.." )
                    .should().dependOnClassesThat().resideInAPackage( "..adapter.." )
                    .because( "the domain is the center of the hexagon - it must have no idea adapters exist" );

    @ArchTest
    static final ArchRule ports_must_not_depend_on_adapters =
            noClasses().that().resideInAPackage( "..application.port.." )
                    .should().dependOnClassesThat().resideInAPackage( "..adapter.." )
                    .because( "ports are the boundary the domain defines - adapters depend on ports, never the reverse" );

    @ArchTest
    static final ArchRule input_adapters_must_not_depend_on_domain_services =
            noClasses().that().resideInAPackage( "..adapter.in.." )
                    .should().dependOnClassesThat().resideInAPackage( "..application.domain.service.." )
                    .because( "input adapters are thin - they must delegate through a *UseCase port, never call a service implementation directly (CLAUDE.md: \"contain no business logic\")" );

    @ArchTest
    static final ArchRule input_adapters_must_not_depend_on_output_adapters =
            noClasses().that().resideInAPackage( "..adapter.in.." )
                    .should().dependOnClassesThat().resideInAPackage( "..adapter.out.." )
                    .because( "adapters only ever talk to the domain through ports, never to another adapter directly" );

    @ArchTest
    static final ArchRule output_adapters_must_not_depend_on_input_adapters =
            noClasses().that().resideInAPackage( "..adapter.out.." )
                    .should().dependOnClassesThat().resideInAPackage( "..adapter.in.." )
                    .because( "adapters only ever talk to the domain through ports, never to another adapter directly" );

    @ArchTest
    static final ArchRule input_ports_are_named_use_case =
            classes().that().resideInAPackage( "..application.port.in.." ).and().areInterfaces()
                    .should().haveSimpleNameEndingWith( "UseCase" )
                    .because( "CLAUDE.md: input ports are named <Verb><Feature>UseCase" );

    @ArchTest
    static final ArchRule output_ports_are_named_port =
            classes().that().resideInAPackage( "..application.port.out.." ).and().areInterfaces()
                    .should().haveSimpleNameEndingWith( "Port" )
                    .because( "CLAUDE.md: output ports end with Port" );

    @ArchTest
    static final ArchRule domain_model_types_do_not_use_model_suffix =
            classes().that().resideInAPackage( "..application.domain.model.." )
                    .should().haveSimpleNameNotEndingWith( "Model" )
                    .because( "CLAUDE.md: domain model types are named after the real-world concept, no suffix (Note, not NoteModel)" );

    @ArchTest
    static final ArchRule domain_service_implementations_are_package_private =
            classes().that().resideInAPackage( "..application.domain.service.." )
                    .and().areTopLevelClasses()
                    .and( ARE_BUILD_GENERATED.negate() )
                    .should().notBePublic()
                    .because( "service implementations are only ever referenced through their *UseCase port - callers outside the feature package never name the class directly" );

    @ArchTest
    static final ArchRule adapters_are_package_private =
            classes().that().resideInAPackage( "..adapter.." )
                    .and().areTopLevelClasses()
                    .and( ARE_BUILD_GENERATED.negate() )
                    .should().notBePublic()
                    .because( "adapters are Spring-managed implementation details wired in via their port interface - nothing references the adapter class by name" );

    // The rules that used to live here about notes/chat/configuration not depending on each other
    // ("notes must stay unaware chat exists", "root configuration must not depend on a feature")
    // now belong to Spring Modulith: ModularityTests verifies the module graph, including
    // notes -> nothing, configuration -> nothing and chat -> notes' two named interfaces only.
    // What is left here is the part Modulith cannot see - the hexagon *inside* a module, and
    // which layer of chat is allowed to know about the notes module at all.

    // Anchored on the full root package, not "..notes..": chat's anti-corruption adapter lives in a
    // package that is itself called "notes" (chat.adapter.out.notes), which a bare "..notes.."
    // pattern would mistake for the notes module.
    private static final String NOTES_MODULE = "com.broadcom.springconsulting.springnotes.notes..";
    private static final String CHAT_MODULE = "com.broadcom.springconsulting.springnotes.chat..";

    @ArchTest
    static final ArchRule chat_touches_notes_only_through_its_event_listener_and_anti_corruption_adapter =
            noClasses().that().resideInAPackage( CHAT_MODULE )
                    .and().resideOutsideOfPackages( "..chat.adapter.in.event..", "..chat.adapter.out.notes.." )
                    .should().dependOnClassesThat().resideInAPackage( NOTES_MODULE )
                    .because( "chat's domain, ports, configuration and other adapters are notes-agnostic: the event listener translates notes' events into chat commands, and the anti-corruption adapter translates notes' read api into chat's own types - nothing else in chat may name a notes type" );

    @ArchTest
    static final ArchRule notes_does_not_know_chat_exists =
            noClasses().that().resideInAPackage( NOTES_MODULE )
                    .should().dependOnClassesThat().resideInAPackage( CHAT_MODULE )
                    .because( "belt and braces with ModularityTests: notes publishes events and a read api for anyone, it never names its consumers" );

}
