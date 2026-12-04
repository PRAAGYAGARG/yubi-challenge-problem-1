package com.yubi.bondengine.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Enforces hexagonal architecture boundaries defined in Section 5.2 (INV-21).
 */
@AnalyzeClasses(packages = "com.yubi.bondengine", importOptions = ImportOption.DoNotIncludeTests.class)
public class LayeringRulesTest {

    @ArchTest
    static final ArchRule domain_must_not_depend_on_outer_layers_or_frameworks =
            noClasses().that().resideInAPackage("..domain..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "..application..",
                            "..adapter..",
                            "..config..",
                            "org.springframework..",
                            "jakarta..",
                            "org.apache.kafka..",
                            "java.sql..",
                            "com.fasterxml.jackson.."
                    );

    @ArchTest
    static final ArchRule application_must_not_depend_on_adapters_or_config =
            noClasses().that().resideInAPackage("..application..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "..adapter..",
                            "..config.."
                    )
                    .allowEmptyShould(true);

    @ArchTest
    static final ArchRule inbound_adapters_must_not_depend_on_outbound_adapters =
            noClasses().that().resideInAPackage("..adapter.in..")
                    .should().dependOnClassesThat().resideInAPackage("..adapter.out..")
                    .allowEmptyShould(true);

    @ArchTest
    static final ArchRule outbound_adapters_must_not_depend_on_inbound_adapters =
            noClasses().that().resideInAPackage("..adapter.out..")
                    .should().dependOnClassesThat().resideInAPackage("..adapter.in..")
                    .allowEmptyShould(true);
}
