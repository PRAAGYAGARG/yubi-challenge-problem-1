package com.yubi.bondengine.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Enforces determinism rules in {@code domain..} (Section 5.2, 11.4, INV-16).
 */
@AnalyzeClasses(packages = "com.yubi.bondengine", importOptions = ImportOption.DoNotIncludeTests.class)
public class DeterminismRulesTest {

    @ArchTest
    static final ArchRule domain_must_not_use_clocks_or_randomness =
            noClasses().that().resideInAPackage("..domain..")
                    .should().callMethod(LocalDate.class, "now")
                    .orShould().callMethod(LocalDateTime.class, "now")
                    .orShould().callMethod(Instant.class, "now")
                    .orShould().callMethod(System.class, "currentTimeMillis")
                    .orShould().callMethod(System.class, "nanoTime")
                    .orShould().callMethod(Math.class, "random")
                    .orShould().callMethod(UUID.class, "randomUUID")
                    .orShould().dependOnClassesThat().areAssignableTo(Random.class)
                    .orShould().dependOnClassesThat().areAssignableTo(ThreadLocalRandom.class)
                    .orShould().dependOnClassesThat().areAssignableTo(SecureRandom.class)
                    .orShould().dependOnClassesThat().areAssignableTo(ThreadLocal.class);

    @ArchTest
    static final ArchRule domain_must_not_convert_double_to_bigdecimal_outside_documented_adapters =
            noClasses().that().resideInAPackage("..domain..")
                    .and().haveSimpleNameNotEndingWith("BrentSolver")
                    .and().haveSimpleNameNotEndingWith("ElasticityEstimator")
                    .should().callMethod(BigDecimal.class, "valueOf", double.class)
                    .orShould().callConstructor(BigDecimal.class, double.class);
}
