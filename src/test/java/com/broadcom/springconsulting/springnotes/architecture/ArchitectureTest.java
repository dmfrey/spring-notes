package com.broadcom.springconsulting.springnotes.architecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaConstructor;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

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

    private static final DescribedPredicate<JavaClass> USE_THE_RETRIER =
            DescribedPredicate.describe(
                    "use NoteChangeRetrier",
                    javaClass -> javaClass.getDirectDependenciesFromSelf().stream()
                            .anyMatch( dependency -> dependency.getTargetClass().getSimpleName().equals( "NoteChangeRetrier" ) )
            );

    @ArchTest
    static final ArchRule domain_must_not_depend_on_adapters =
            noClasses().that().resideInAPackage( "..application.domain.." )
                    .should().dependOnClassesThat().resideInAPackage( "..adapter.." )
                    .because( "the domain is the center of the hexagon - it must have no idea adapters exist" );

    // Jackson's annotations are the one exception: the event records are the stored JSON format.
    @ArchTest
    static final ArchRule domain_model_is_plain_java =
            classes().that().resideInAPackage( "..application.domain.model.." )
                    .should().onlyDependOnClassesThat().resideInAnyPackage(
                            "java..", "..application.domain.model..", "com.fasterxml.jackson.annotation.." )
                    .because( "the rules about notes must be readable and testable without Spring, a database or a mock" );

    @ArchTest
    static final ArchRule only_events_know_about_json =
            noClasses().that().resideInAPackage( "..application.domain.model.." )
                    .and().resideOutsideOfPackage( "..application.domain.model.event.." )
                    .should().dependOnClassesThat().resideInAPackage( "com.fasterxml.jackson.." )
                    .because( "how a note looks to API callers is decided by the endpoint's response records" );

    // Looks inside generics, so ResponseEntity<Note> and List<Note> count too, but it can't see what is
    // behind Object or ResponseEntity<?>. A port's type counts because it can hold a domain type. Enums
    // are only names, and an event's JSON is already a fixed format because it is stored and published.
    private static final DescribedPredicate<JavaMethod> RETURN_A_DOMAIN_TYPE =
            DescribedPredicate.describe(
                    "return a type from the domain model or a port",
                    method -> method.getReturnType().getAllInvolvedRawTypes().stream()
                            .anyMatch( resideInAnyPackage( "..application.domain.model..", "..application.port.." )
                                    .and( resideOutsideOfPackage( "..application.domain.model.event.." ) )
                                    .and( type -> !type.isEnum() ) )
            );

    // On every method, so that it covers what a response record contains as well as what an endpoint returns.
    @ArchTest
    static final ArchRule input_adapters_must_not_return_domain_types =
            noMethods().that( RETURN_A_DOMAIN_TYPE )
                    .should().beDeclaredInClassesThat().resideInAPackage( "..adapter.in.." )
                    .because( "adding a method to a domain type must never change the API's JSON - map it to a response record" );

    // Any access to a constructor, so that a reference (NoteUpdated::new) counts as well as a call.
    private static final DescribedPredicate<JavaAccess<?>> CONSTRUCT_AN_EVENT =
            DescribedPredicate.describe(
                    "constructs an event",
                    access -> access.getTarget().getName().equals( JavaConstructor.CONSTRUCTOR_NAME )
                            && access.getTargetOwner().getPackageName().endsWith( ".application.domain.model.event" )
            );

    // The backfill is the exception: it records notes that already existed, so nothing is being decided.
    @ArchTest
    static final ArchRule only_the_domain_model_creates_events =
            noClasses().that().resideOutsideOfPackage( "..application.domain.model.." )
                    .and().doNotHaveFullyQualifiedName( "com.broadcom.springconsulting.springnotes.notes.application.domain.service.NoteEventBackfillRunner" )
                    .should().accessTargetWhere( CONSTRUCT_AN_EVENT )
                    .because( "an event is the outcome of a rule being checked - services ask Note for it, they never write one themselves" );

    @ArchTest
    static final ArchRule application_must_not_know_the_database =
            noClasses().that().resideInAPackage( "..application.." )
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.springframework.dao..", "org.springframework.jdbc..", "org.springframework.data..",
                            "org.postgresql..", "java.sql..", "javax.sql.." )
                    .because( "output adapters translate database failures into domain exceptions (ConcurrentNoteChangeException), services never catch a database one" );

    // On the whole annotation package, not just annotated methods: @Transactional works from the class
    // and from the use case interface too.
    @ArchTest
    static final ArchRule retried_changes_must_not_open_their_own_transaction =
            noClasses().that( USE_THE_RETRIER ).or().resideInAPackage( "..application.port.in.." )
                    .should().dependOnClassesThat().resideInAPackage( "org.springframework.transaction.annotation.." )
                    .because( "NoteChangeRetrier opens a new transaction per attempt - one opened around it would be aborted by the first conflict, and every retry with it" );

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

    // Anchored on the full root package on purpose: chat has a package literally named
    // adapter.out.notes, which a bare "..notes.." pattern would mistake for the notes feature.
    static final String NOTES_FEATURE = "com.broadcom.springconsulting.springnotes.notes..";
    static final String CHAT_FEATURE = "com.broadcom.springconsulting.springnotes.chat..";

    @ArchTest
    static final ArchRule notes_must_not_depend_on_chat =
            noClasses().that().resideInAPackage( NOTES_FEATURE )
                    .should().dependOnClassesThat().resideInAPackage( CHAT_FEATURE )
                    .because( "notes must stay unaware chat exists - chat reacts to notes' published events over RabbitMQ, not the reverse" );

    @ArchTest
    static final ArchRule chat_touches_notes_only_through_its_listener_and_anti_corruption_adapter =
            noClasses().that().resideInAPackage( CHAT_FEATURE )
                    .and().resideOutsideOfPackages(
                            "com.broadcom.springconsulting.springnotes.chat.adapter.out.messaging..",
                            "com.broadcom.springconsulting.springnotes.chat.adapter.out.notes.." )
                    .should().dependOnClassesThat().resideInAPackage( NOTES_FEATURE )
                    .because( "chat's coupling to notes is confined to the event listener (which knows the event types) and the adapter that reads a note through notes' use cases and translates it into chat's own NoteSource" );

    @ArchTest
    static final ArchRule root_configuration_must_not_depend_on_a_specific_feature =
            noClasses().that().resideInAPackage( "com.broadcom.springconsulting.springnotes.configuration" )
                    .should().dependOnClassesThat().resideInAnyPackage( NOTES_FEATURE, CHAT_FEATURE )
                    .because( "root configuration is cross-cutting only (security, observability, ...) - feature-scoped wiring belongs in each feature's own configuration package" );

}
