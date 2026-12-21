/**
 * Cross-cutting application configuration (security, observability, JDBC, event-publication
 * plumbing). A Spring Modulith module in its own right with no allowed dependencies: it must not
 * reach into any feature module. Features own their wiring in their own {@code configuration}
 * package.
 */
@org.springframework.modulith.ApplicationModule(
        displayName = "Platform configuration",
        allowedDependencies = {}
)
package com.broadcom.springconsulting.springnotes.configuration;
