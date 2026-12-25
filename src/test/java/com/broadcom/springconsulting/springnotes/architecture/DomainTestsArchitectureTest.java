package com.broadcom.springconsulting.springnotes.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// ArchitectureTest looks at production classes only; this looks at the tests.
@AnalyzeClasses(
        packages = "com.broadcom.springconsulting.springnotes",
        importOptions = ImportOption.OnlyIncludeTests.class
)
class DomainTestsArchitectureTest {

    @ArchTest
    static final ArchRule domain_model_tests_are_plain_java =
            noClasses().that().resideInAPackage( "..application.domain.model.." )
                    .should().dependOnClassesThat().resideInAnyPackage( "org.springframework..", "org.mockito..", "org.testcontainers.." )
                    .because( "a domain rule that needs a container, a context or a mock to test is not in the domain" );

}
