package com.iam;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static com.tngtech.archunit.lang.conditions.ArchConditions.beAnnotatedWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.iam.authorization.PublicEndpoint;
import com.iam.authorization.RequiresPermission;
import com.iam.authorization.SelfService;
import com.iam.common.tenancy.SystemTransactional;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import jakarta.persistence.Entity;
import jakarta.persistence.MappedSuperclass;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Rules a reviewer would otherwise have to remember. */
@AnalyzeClasses(packages = "com.iam", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final DescribedPredicate<JavaMethod> ENDPOINT =
            DescribedPredicate.describe("endpoints", method -> method.isMetaAnnotatedWith(RequestMapping.class));

    /** The interceptor refuses such endpoints at runtime; this finds them at build time. */
    @ArchTest
    static final ArchRule every_endpoint_declares_who_may_call_it = methods()
            .that(ENDPOINT)
            .should(beAnnotatedWith(RequiresPermission.class)
                    .or(beAnnotatedWith(SelfService.class))
                    .or(beAnnotatedWith(PublicEndpoint.class)));

    @ArchTest
    static final ArchRule modules_have_no_cycles =
            slices().matching("com.iam.(*)..").should().beFreeOfCycles();

    @ArchTest
    static final ArchRule shared_code_knows_no_module = noClasses()
            .that()
            .resideInAPackage("com.iam.common..")
            .should()
            .dependOnClassesThat(resideInAPackage("com.iam..").and(resideOutsideOfPackage("com.iam.common..")));

    @ArchTest
    static final ArchRule controllers_leave_persistence_to_services = noClasses()
            .that()
            .areAnnotatedWith(RestController.class)
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework.jdbc..", "jakarta.persistence..");

    /** Reading events is ordinary; crossing tenants to read them must never be. */
    @ArchTest
    static final ArchRule reporting_never_leaves_its_tenant = noClasses()
            .that()
            .resideInAnyPackage("..insight..", "..authorization.policy..", "..organization..")
            .and()
            .doNotHaveSimpleName("OrganizationService")
            .should()
            .dependOnClassesThat()
            .areAssignableTo(SystemTransactional.class);

    /** Persistence callbacks are exempt: Hibernate creates entities and cannot pass them a clock. */
    @ArchTest
    static final ArchRule time_is_injected = noClasses()
            .that()
            .areNotAnnotatedWith(Entity.class)
            .and()
            .areNotAnnotatedWith(MappedSuperclass.class)
            .should()
            .callMethod(Instant.class, "now")
            .orShould()
            .callMethod(LocalDate.class, "now")
            .orShould()
            .callMethod(LocalDateTime.class, "now");

    @ArchTest
    static final ArchRule controllers_are_internal =
            classes().that().areAnnotatedWith(RestController.class).should().bePackagePrivate();
}
