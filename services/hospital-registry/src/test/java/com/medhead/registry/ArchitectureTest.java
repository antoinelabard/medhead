package com.medhead.registry;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Direction des dépendances de l'architecture hexagonale (AD-2).
 */
@AnalyzeClasses(packages = "com.medhead.registry", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domainDependsOnlyOnJavaAndItself = classes().that().resideInAPackage("..domain..")
            .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "..domain..")
            .because("le domaine n'importe aucun framework et ne dépend d'aucune autre couche (AD-2)")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule applicationDependsOnNoAdapter = noClasses().that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAPackage("..adapters..")
            .because("les adaptateurs dépendent des ports de l'application, jamais l'inverse (AD-2)")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule adaptersDoNotDependOnEachOther = slices().matching("com.medhead.registry.adapters.(*).(*)..")
            .should().notDependOnEachOther()
            .because("aucune dépendance entre adaptateurs, entrants comme sortants (AD-2)")
            .allowEmptyShould(true);
}
