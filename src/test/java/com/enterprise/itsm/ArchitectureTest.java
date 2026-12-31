package com.enterprise.itsm;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

import com.enterprise.itsm.shared.security.Authenticated;
import com.enterprise.itsm.shared.security.PublicEndpoint;
import com.enterprise.itsm.shared.security.RequiresPermission;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

class ArchitectureTest {

    private static final String BASE = "com.enterprise.itsm";

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE);

    @Test
    void a1_sharedDoesNotDependOnAnyModule() {
        ArchRule rule = noClasses()
                .that().resideInAPackage(BASE + ".shared..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        BASE + ".core..",
                        BASE + ".assets..",
                        BASE + ".servicedesk..",
                        BASE + ".problems.."
                )
                .allowEmptyShould(true);
        rule.check(CLASSES);
    }

    @Test
    void a2_respectsModuleDependencyDirection() {
        noClasses()
                .that().resideInAPackage(BASE + ".core..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        BASE + ".assets..",
                        BASE + ".servicedesk..",
                        BASE + ".problems.."
                )
                .allowEmptyShould(true)
                .check(CLASSES);

        noClasses()
                .that().resideInAPackage(BASE + ".assets..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        BASE + ".servicedesk..",
                        BASE + ".problems.."
                )
                .allowEmptyShould(true)
                .check(CLASSES);

        noClasses()
                .that().resideInAPackage(BASE + ".servicedesk..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".problems..")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void a3_crossModuleAccessOnlyViaApplicationPackage() {
        String[] modules = {"core", "assets", "servicedesk", "problems"};
        for (String source : modules) {
            for (String target : modules) {
                if (source.equals(target)) {
                    continue;
                }
                noClasses()
                        .that().resideInAPackage(BASE + "." + source + "..")
                        .should().dependOnClassesThat().resideInAnyPackage(
                                BASE + "." + target + ".api..",
                                BASE + "." + target + ".domain..",
                                BASE + "." + target + ".persistence..",
                                BASE + "." + target + "..api..",
                                BASE + "." + target + "..domain..",
                                BASE + "." + target + "..persistence.."
                        )
                        .allowEmptyShould(true)
                        .check(CLASSES);
            }
        }
    }

    @Test
    void a4_apiDoesNotDependOnPersistence() {
        noClasses()
                .that().resideInAPackage("..api..")
                .should().dependOnClassesThat().resideInAPackage("..persistence..")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void a5_domainDoesNotDependOnOuterLayersOrSpring() {
        noClasses()
                .that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        BASE + "..api..",
                        BASE + "..application..",
                        BASE + "..persistence..",
                        "org.springframework.."
                )
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void a6_scheduledOnlyInJobClasses() {
        methods()
                .that().areAnnotatedWith(Scheduled.class)
                .should().beDeclaredInClassesThat().haveSimpleNameEndingWith("Job")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void a7_controllerEndpointsDeclareAccessAnnotation() {
        DescribedPredicate<JavaMethod> controllerHandlerMethod = new DescribedPredicate<>("be a controller mapping method") {
            @Override
            public boolean test(JavaMethod method) {
                boolean inController = method.getOwner().isAnnotatedWith(RestController.class)
                        || method.getOwner().isAnnotatedWith(Controller.class);
                boolean hasMapping = method.isAnnotatedWith(RequestMapping.class)
                        || method.isAnnotatedWith(GetMapping.class)
                        || method.isAnnotatedWith(PostMapping.class)
                        || method.isAnnotatedWith(PutMapping.class)
                        || method.isAnnotatedWith(PatchMapping.class)
                        || method.isAnnotatedWith(DeleteMapping.class);
                return inController && hasMapping;
            }
        };

        methods()
                .that(controllerHandlerMethod)
                .should().beAnnotatedWith(RequiresPermission.class)
                .orShould().beAnnotatedWith(Authenticated.class)
                .orShould().beAnnotatedWith(PublicEndpoint.class)
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void a8_entitiesHaveNoPublicSetters() {
        noMethods()
                .that().areDeclaredInClassesThat().areAnnotatedWith(Entity.class)
                .and().arePublic()
                .should().haveNameMatching("set[A-Z].*")
                .allowEmptyShould(true)
                .check(CLASSES);
    }
}
