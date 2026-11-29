package github.angellarios.chatbotai;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import jakarta.persistence.Entity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RestController;

/** The layered architecture (AGENTS.md) is enforced by the build: a wrong dependency fails the tests. */
@AnalyzeClasses(packages = "github.angellarios.chatbotai", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule layersOnlyCallDownwards = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .withOptionalLayers(true)
            .layer("Controller").definedBy("..controller..")
            .layer("Service").definedBy("..service..")
            .layer("Scheduler").definedBy("..scheduler..")
            .layer("Repository").definedBy("..repository..")
            .layer("Model").definedBy("..model..")
            .whereLayer("Controller").mayNotBeAccessedByAnyLayer()
            .whereLayer("Scheduler").mayNotBeAccessedByAnyLayer()
            .whereLayer("Service").mayOnlyBeAccessedByLayers("Controller", "Scheduler")
            .whereLayer("Repository").mayOnlyBeAccessedByLayers("Service", "Scheduler");

    @ArchTest
    static final ArchRule controllersNeverTouchRepositories = noClasses().that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().resideInAPackage("..repository..")
            .allowEmptyShould(true);

    // enums such as UserRole may be shared; JPA entities may not leave the service layer
    @ArchTest
    static final ArchRule controllersNeverSeeEntities = noClasses().that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Entity")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule dtosNeverExposeEntities = noClasses().that().resideInAPackage("..dto..")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Entity")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule transactionsLiveInServices = methods().that().areAnnotatedWith(Transactional.class)
            .should().beDeclaredInClassesThat().resideInAPackage("..service..")
            .allowEmptyShould(true);

    // A public method that delegates to another method of the same class bypasses Spring's proxy, so it needs
    // its own @Transactional (the expiry job once ran without a transaction because of exactly that).
    @ArchTest
    static final ArchRule everyPublicBookingMethodIsTransactional = methods().that().areDeclaredIn(github.angellarios.chatbotai.service.BookingService.class)
            .and().arePublic()
            .should().beAnnotatedWith(Transactional.class);

    @ArchTest
    static final ArchRule noTransactionalClassesOutsideServices = classes().that().areAnnotatedWith(Transactional.class)
            .should().resideInAPackage("..service..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule entitiesAreModelClassesNamedEntity = classes().that().areAnnotatedWith(Entity.class)
            .should().resideInAPackage("..model..").andShould().haveSimpleNameEndingWith("Entity");

    @ArchTest
    static final ArchRule repositoriesAreSpringDataInterfaces = classes().that().resideInAPackage("..repository..")
            .and().haveSimpleNameEndingWith("Repository")
            .should().beInterfaces().andShould().beAssignableTo(JpaRepository.class);

    // the only other things that may live next to the repositories are read-only query projections
    @ArchTest
    static final ArchRule onlyRepositoriesAndRowProjectionsLiveInTheRepositoryPackage = classes().that().resideInAPackage("..repository..")
            .should().haveSimpleNameEndingWith("Repository").orShould().haveSimpleNameEndingWith("Row");

    @ArchTest
    static final ArchRule controllersLiveInTheControllerPackage = classes()
            .that().areAnnotatedWith(RestController.class).or().areAnnotatedWith(Controller.class)
            .should().resideInAPackage("..controller..").andShould().haveSimpleNameEndingWith("Controller")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule constructorInjectionOnly = fields().should().notBeAnnotatedWith(Autowired.class);

    @ArchTest
    static final ArchRule noPackageCycles = slices().matching("github.angellarios.chatbotai.(*)..").should().beFreeOfCycles();
}
