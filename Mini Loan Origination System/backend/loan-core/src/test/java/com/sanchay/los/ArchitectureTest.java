package com.sanchay.los;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZonedDateTime;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Layering and clock rules enforced at build time. */
class ArchitectureTest {
    static JavaClasses classes;

    @BeforeAll
    static void load() {
        classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.sanchay.los");
    }

    @Test
    void daoNeverDependsOnServiceOrUtilities() {
        ArchRule rule = noClasses().that().resideInAPackage("..los.dao..")
                .should().dependOnClassesThat().resideInAnyPackage("..los.service..", "..los.utility..", "..los.web..",
                        "..los.console..", "..los.config..");
        rule.check(classes);
    }

    @Test
    void modelIsALeaf() {
        noClasses().that().resideInAPackage("..los.model..")
                .should().dependOnClassesThat().resideInAnyPackage("..los.dao..", "..los.service..", "..los.utility..",
                        "..los.config..", "java.sql..")
                .check(classes);
    }

    @Test
    void helperUtilitiesDoNotDependOnServicesOrDaos() {
        noClasses().that().resideInAPackage("com.sanchay.los.utility")
                .should().dependOnClassesThat().resideInAnyPackage("..los.service..", "..los.dao..")
                .check(classes);
    }

    @Test
    void servicesDoNotDependOnSchedulerOrFrontEnds() {
        noClasses().that().resideInAPackage("..los.service..")
                .should().dependOnClassesThat().resideInAnyPackage("..los.utility.scheduler..", "..los.verification..",
                        "..los.console..", "..los.web..")
                .check(classes);
    }

    @Test
    void noFrameworkPersistence() {
        noClasses().should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.hibernate..",
                "org.springframework.jdbc..", "org.springframework.data..", "org.jooq..", "org.apache.ibatis..")
                .check(classes);
    }

    @Test
    void onlyBusinessClockReadsTheTime() {
        noClasses().that().doNotHaveFullyQualifiedName("com.sanchay.los.service.BusinessClock")
                .should().callMethod(LocalDate.class, "now")
                .orShould().callMethod(LocalDateTime.class, "now")
                .orShould().callMethod(LocalTime.class, "now")
                .orShould().callMethod(Instant.class, "now")
                .orShould().callMethod(ZonedDateTime.class, "now")
                .orShould().callMethod(LocalDate.class, "now", java.time.ZoneId.class)
                .orShould().callMethod(LocalDateTime.class, "now", java.time.ZoneId.class)
                .orShould().callMethod(System.class, "currentTimeMillis")
                .because("all dates and times must come from BusinessClock (business date override)")
                .check(classes);
    }

    @Test
    void noDoubleOrFloatMoneyInModel() {
        fields().that().areDeclaredInClassesThat().resideInAPackage("..los.model..")
                .should().notHaveRawType(double.class).andShould().notHaveRawType(Double.class)
                .andShould().notHaveRawType(float.class).andShould().notHaveRawType(Float.class)
                .check(classes);
    }
}
