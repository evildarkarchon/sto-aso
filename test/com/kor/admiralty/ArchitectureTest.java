/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Guards ASO's architectural seams across six {@link Nested} contract groups:
 * domain boundaries, persistence and application lifecycle, Ship Artwork,
 * Ship Filter, JavaFX UI modules, and permanent Swing/legacy bans.
 */
class ArchitectureTest {

    private static final Path SOURCE_ROOT = Path.of("src", "com", "kor", "admiralty");

    @Nested
    class DomainBoundaries {

        /**
         * Keeps Assignment a final immutable domain record without UI, Swing, AWT, or JavaFX
         * imports and rejects any return of the retired AssignmentView type.
         */
        @Test
        void assignmentRemainsAnImmutableDomainRecordAndAssignmentViewIsAbsent() throws IOException {
            Class<?> assignment = com.kor.admiralty.beans.Assignment.class;
            Path assignmentSource = SOURCE_ROOT.resolve("beans/Assignment.java");
            List<Path> productionSources = javaSourcesUnder(SOURCE_ROOT);

            assertAll(
                    () -> assertTrue(assignment.isRecord(),
                            "Assignment must remain an immutable record"),
                    () -> assertTrue(Modifier.isFinal(assignment.getModifiers()),
                            "Assignment must remain final"),
                    () -> assertNoUiImports(SOURCE_ROOT.resolve("beans"), List.of("Assignment.java")),
                    () -> assertFalse(Files.exists(SOURCE_ROOT.resolve("beans/AssignmentView.java")),
                            "Retired AssignmentView source must remain deleted"),
                    () -> assertEquals(0, countSourcesDeclaringType(productionSources, "AssignmentView"),
                            "Retired AssignmentView type must not return"));
        }

        /**
         * Keeps Admiral owning fixed Assignment slots atomically without a bulk
         * list setter or a nested PropertyChangeListener bridge.
         */
        @Test
        void admiralOwnsAssignmentsAtomicallyWithoutBulkSetterOrListenerBridge() {
            Class<?> admiral = com.kor.admiralty.beans.Admiral.class;
            List<String> bulkAssignmentSetters = Arrays.stream(admiral.getDeclaredMethods())
                    .filter(method -> "setAssignments".equals(method.getName()))
                    .map(java.lang.reflect.Method::toGenericString)
                    .toList();
            List<String> listenerFields = Arrays.stream(admiral.getDeclaredFields())
                    .filter(field -> java.beans.PropertyChangeListener.class.isAssignableFrom(field.getType()))
                    .map(java.lang.reflect.Field::getName)
                    .toList();

            assertAll(
                    () -> assertEquals(List.of(), bulkAssignmentSetters,
                            "Admiral must not declare retired setAssignments"),
                    () -> assertEquals(List.of(), listenerFields,
                            "Admiral must not hold a PropertyChangeListener bridge for Assignments"));
        }

        /**
         * Locks {@code Admiral.PROP_USAGE} over {@code PropertyChangeListener}, keeps
         * {@code Admiral} and {@code RosterChange} free of UI/Swing/AWT/JavaFX imports,
         * and rejects any separate usage-listener interface or registration methods.
         */
        @Test
        void admiralPublishesPropUsageThroughPropertyChangeSeamWithoutUsageListenerOrUiImports()
                throws IOException, ReflectiveOperationException {
            Class<?> admiral = com.kor.admiralty.beans.Admiral.class;
            Class<?> rosterChange = com.kor.admiralty.beans.RosterChange.class;
            java.lang.reflect.Field propUsage = admiral.getDeclaredField("PROP_USAGE");
            int propUsageModifiers = propUsage.getModifiers();

            Set<String> declaredListenerMethods = Arrays.stream(admiral.getDeclaredMethods())
                    .filter(method -> !method.isSynthetic())
                    .map(java.lang.reflect.Method::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).contains("listener"))
                    .collect(Collectors.toSet());
            Set<String> expectedListenerMethods = Set.of(
                    "addPropertyChangeListener",
                    "removePropertyChangeListener",
                    "addRosterChangeListener",
                    "removeRosterChangeListener");
            Set<String> exposedUsageMethods = Arrays.stream(admiral.getDeclaredMethods())
                    .filter(method -> !method.isSynthetic())
                    .filter(method -> Modifier.isPublic(method.getModifiers())
                            || Modifier.isProtected(method.getModifiers()))
                    .map(java.lang.reflect.Method::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).contains("usage"))
                    .collect(Collectors.toSet());

            Path beansRoot = SOURCE_ROOT.resolve("beans");
            List<Path> productionSources = javaSourcesUnder(SOURCE_ROOT);
            List<Path> usageListenerFiles = productionSources.stream()
                    .filter(path -> {
                        String fileName = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        return fileName.contains("usage") && fileName.contains("listener");
                    })
                    .toList();
            Pattern usageListenerDeclaration = Pattern.compile(
                    "\\b(?:class|@?interface|record|enum)\\s+\\w*Usage\\w*Listener\\w*\\b",
                    Pattern.CASE_INSENSITIVE);
            List<Path> usageListenerDeclarations = new ArrayList<>();
            for (Path source : productionSources) {
                if (usageListenerDeclaration.matcher(codeTokensOnly(Files.readString(source))).find()) {
                    usageListenerDeclarations.add(source);
                }
            }

            int rosterChangeModifiers = rosterChange.getModifiers();
            assertAll(
                    () -> assertTrue(Modifier.isPublic(propUsageModifiers),
                            "Admiral.PROP_USAGE must be public"),
                    () -> assertTrue(Modifier.isStatic(propUsageModifiers),
                            "Admiral.PROP_USAGE must be static"),
                    () -> assertTrue(Modifier.isFinal(propUsageModifiers),
                            "Admiral.PROP_USAGE must be final"),
                    () -> assertSame(String.class, propUsage.getType(),
                            "Admiral.PROP_USAGE must be a String constant"),
                    () -> assertEquals("usage", propUsage.get(null),
                            "Admiral.PROP_USAGE must equal \"usage\""),
                    () -> assertEquals(expectedListenerMethods, declaredListenerMethods,
                            "Admiral must not introduce any separate usage-listener registration methods"),
                    () -> assertEquals(Set.of("clearUsage", "getUsageCounts"), exposedUsageMethods,
                            "Admiral usage surface must remain clearUsage and getUsageCounts"),
                    () -> assertEquals(List.of(), usageListenerFiles,
                            "Production sources must not introduce a separate usage-listener file"),
                    () -> assertEquals(List.of(), usageListenerDeclarations,
                            "Production sources must not declare a separate usage-listener type"),
                    () -> assertTrue(Modifier.isPublic(rosterChangeModifiers),
                            "RosterChange must remain public"),
                    () -> assertTrue(Modifier.isFinal(rosterChangeModifiers),
                            "RosterChange must remain final"),
                    () -> assertEquals(List.of(), exposedConstructors(rosterChange),
                            "RosterChange must not expose public or protected constructors"),
                    () -> assertEquals(List.of("getAfter", "getBefore"), declaredPublicMethods(rosterChange),
                            "RosterChange must remain unchanged without an Admiral accessor"),
                    () -> assertEquals(List.of(), declaredProtectedMethods(rosterChange),
                            "RosterChange must not expose protected methods"),
                    () -> assertEquals(List.of(), exposedFields(rosterChange),
                            "RosterChange must not expose public or protected fields"));

            assertNoUiImports(beansRoot, List.of("Admiral.java", "RosterChange.java"));
        }

        /** Verifies deployment presentation markup remains outside the Admiral domain seam. */
        @Test
        void admiralContainsNoDeploymentPresentationText() throws IOException {
            Path admiralSource = SOURCE_ROOT.resolve("beans/Admiral.java");
            String source = Files.readString(admiralSource);

            assertAll(
                    () -> assertFalse(source.contains("<html>")),
                    () -> assertFalse(source.contains("Active ship(s) assigned")),
                    () -> assertFalse(source.contains("One-time ship(s) assigned")),
                    () -> assertFalse(source.contains("These ships have already been assigned.")));
        }

        /** Verifies runtime Admiral types remain independent of the JAXB wire representation. */
        @Test
        void runtimeAdmiralTypesDoNotImportJaxb() throws IOException {
            Path beansRoot = SOURCE_ROOT.resolve("beans");

            assertAll(
                    () -> assertNoImport(beansRoot.resolve("Admiral.java"), "jakarta.xml.bind"),
                    () -> assertNoImport(beansRoot.resolve("Admirals.java"), "jakarta.xml.bind"));
        }

        /** Keeps Admirals free of retired name-lookup, faction-query, and array helpers. */
        @Test
        void admiralsExcludesRetiredHelpers() {
            Class<?> admirals = com.kor.admiralty.beans.Admirals.class;
            Set<String> retiredAdmiralsMethods = Set.of(
                    "findByName",
                    "getFederationAdmirals",
                    "getKlingonAdmirals",
                    "getRomulanAdmirals",
                    "getJemHadarAdmirals",
                    "getPlayerFactionAdmirals",
                    "toArray");
            List<String> declaredRetired = Arrays.stream(admirals.getDeclaredMethods())
                    .map(java.lang.reflect.Method::getName)
                    .filter(retiredAdmiralsMethods::contains)
                    .sorted()
                    .toList();
            assertEquals(List.of(), declaredRetired,
                    "Admirals must not declare retired lookup, faction-query, or array helpers");
        }

        /** Keeps SpecialAbility a final, non-Comparable domain value without UI imports. */
        @Test
        void specialAbilityRemainsAClosedDomainValueWithoutUiImports() {
            Class<?> ability = com.kor.admiralty.beans.SpecialAbility.class;
            List<String> expectedPublicMethods = List.of(
                    "description",
                    "equals",
                    "hashCode",
                    "none",
                    "parse",
                    "parseStatus",
                    "parseStrict",
                    "toString");

            assertAll(
                    () -> assertTrue(Modifier.isFinal(ability.getModifiers()),
                            "SpecialAbility must be final"),
                    () -> assertFalse(Comparable.class.isAssignableFrom(ability),
                            "SpecialAbility must not implement Comparable"),
                    () -> assertEquals(List.of(), exposedConstructors(ability),
                            "SpecialAbility must only be constructed through factory methods"),
                    () -> assertEquals(expectedPublicMethods, declaredPublicMethods(ability),
                            "Unexpected public SpecialAbility API"));
            assertNoUiImports(SOURCE_ROOT.resolve("beans"), List.of("SpecialAbility.java"));
        }

        /** Keeps StarshipTrait a final immutable domain record without UI, txtmark, or commonmark imports. */
        @Test
        void starshipTraitRemainsAnImmutableDomainRecordWithoutUiOrMarkdownImports() throws IOException {
            Class<?> trait = com.kor.admiralty.beans.StarshipTrait.class;
            Path traitSource = SOURCE_ROOT.resolve("beans/StarshipTrait.java");

            assertAll(
                    () -> assertTrue(trait.isRecord(),
                            "StarshipTrait must remain an immutable record"),
                    () -> assertTrue(Modifier.isFinal(trait.getModifiers()),
                            "StarshipTrait must remain final"),
                    () -> assertNoImport(traitSource, "com.github.rjeschke.txtmark"),
                    () -> assertNoImport(traitSource, "org.commonmark"));
            assertNoUiImports(SOURCE_ROOT.resolve("beans"), List.of("StarshipTrait.java"));
        }

        /** Keeps Ship a public final immutable domain class without setters or retired methods. */
        @Test
        void shipRemainsAFinalImmutableDomainClassWithoutSettersOrRetiredMethods() {
            Class<?> ship = com.kor.admiralty.beans.Ship.class;
            List<String> setterMethods = Arrays.stream(ship.getDeclaredMethods())
                    .map(java.lang.reflect.Method::getName)
                    .filter(name -> name.startsWith("set"))
                    .sorted()
                    .toList();
            Set<String> retiredMethods = Set.of("getDisplayName", "nullShip", "withTrait");
            List<String> declaredRetiredMethods = Arrays.stream(ship.getDeclaredMethods())
                    .map(java.lang.reflect.Method::getName)
                    .filter(retiredMethods::contains)
                    .sorted()
                    .toList();

            assertAll(
                    () -> assertTrue(Modifier.isPublic(ship.getModifiers()),
                            "Ship must remain public"),
                    () -> assertTrue(Modifier.isFinal(ship.getModifiers()),
                            "Ship must remain final"),
                    () -> assertFalse(ship.isInterface(),
                            "Ship must be a concrete class rather than an interface"),
                    () -> assertFalse(Cloneable.class.isAssignableFrom(ship),
                            "Ship must not implement Cloneable"),
                    () -> assertEquals(List.of(), setterMethods,
                            "Ship must not declare set* mutator methods"),
                    () -> assertEquals(List.of(), declaredRetiredMethods,
                            "Ship must not declare getDisplayName, nullShip, or withTrait"));
            assertNoUiImports(SOURCE_ROOT.resolve("beans"), List.of("Ship.java"));
        }

        /** Keeps AssignmentTemplate and Event immutable domain records without sentinels. */
        @Test
        void assignmentTemplateAndEventRemainImmutableDomainRecordsWithoutSentinels() {
            Class<?> template = com.kor.admiralty.beans.AssignmentTemplate.class;
            Class<?> event = com.kor.admiralty.beans.Event.class;
            List<String> templateSentinels = Arrays.stream(template.getDeclaredFields())
                    .map(java.lang.reflect.Field::getName)
                    .filter("ASSIGNMENT_NONE"::equals)
                    .toList();
            List<String> eventSentinels = Arrays.stream(event.getDeclaredFields())
                    .map(java.lang.reflect.Field::getName)
                    .filter("EVENT_NONE"::equals)
                    .toList();

            assertAll(
                    () -> assertTrue(Modifier.isPublic(template.getModifiers())),
                    () -> assertTrue(Modifier.isFinal(template.getModifiers())),
                    () -> assertTrue(template.isRecord()),
                    () -> assertEquals(List.of(), templateSentinels),
                    () -> assertTrue(Modifier.isPublic(event.getModifiers())),
                    () -> assertTrue(Modifier.isFinal(event.getModifiers())),
                    () -> assertTrue(event.isRecord()),
                    () -> assertEquals(List.of(), eventSentinels));
            assertNoUiImports(SOURCE_ROOT.resolve("beans"), List.of("AssignmentTemplate.java", "Event.java"));
        }

        /** Locks sealed DeploymentOutcome, its four rejection records, and package-private Deployment. */
        @Test
        void deploymentOutcomeRemainsSealedWithValidatedRejectionRecordsAndPackagePrivateDeployment()
                throws IOException {
            Class<?> outcome = com.kor.admiralty.beans.DeploymentOutcome.class;
            Class<?> rejection = com.kor.admiralty.beans.DeploymentRejection.class;
            Class<?> deployment = com.kor.admiralty.beans.Deployment.class;
            Class<?> stale = com.kor.admiralty.beans.DeploymentRejection.StaleSolution.class;
            Class<?> unavailable = com.kor.admiralty.beans.DeploymentRejection.UnavailableCard.class;
            Class<?> duplicate = com.kor.admiralty.beans.DeploymentRejection.DuplicateCard.class;
            Class<?> insufficient = com.kor.admiralty.beans.DeploymentRejection.InsufficientOneTimeQuantity.class;

            Path beansRoot = SOURCE_ROOT.resolve("beans");
            List<Path> productionSources = javaSourcesUnder(SOURCE_ROOT);
            assertAll(
                    () -> assertTrue(Modifier.isPublic(outcome.getModifiers()) && outcome.isInterface() && outcome.isSealed()),
                    () -> assertEquals(Set.of(deployment, rejection), Set.of(outcome.getPermittedSubclasses())),
                    () -> assertTrue(Modifier.isPublic(rejection.getModifiers()) && rejection.isInterface() && rejection.isSealed()),
                    () -> assertTrue(outcome.isAssignableFrom(rejection)),
                    () -> assertEquals(Set.of(stale, unavailable, duplicate, insufficient),
                            Set.of(rejection.getPermittedSubclasses())),
                    () -> assertEquals(List.of(), Arrays.stream(rejection.getDeclaredMethods())
                            .filter(m -> !m.isSynthetic()).map(java.lang.reflect.Method::getName).toList()),
                    () -> assertEquals(List.of(), declaredMethodsNamed(unavailable, "ship")),
                    () -> assertEquals(List.of(), declaredMethodsNamed(duplicate, "ship")),
                    () -> assertTrue(Modifier.isPublic(deployment.getModifiers()) && Modifier.isFinal(deployment.getModifiers())),
                    () -> assertTrue(outcome.isAssignableFrom(deployment)),
                    () -> assertEquals(List.of(), exposedConstructors(deployment)),
                    () -> assertFalse(Files.exists(beansRoot.resolve("DeploymentRejectionReason.java"))),
                    () -> assertEquals(0L, countSourcesDeclaringType(productionSources, "DeploymentRejectionReason")));

            for (Class<?> variant : List.of(stale, unavailable, duplicate, insufficient)) {
                int modifiers = variant.getModifiers();
                assertAll(
                        () -> assertTrue(Modifier.isPublic(modifiers) && Modifier.isFinal(modifiers) && variant.isRecord()),
                        () -> assertTrue(rejection.isAssignableFrom(variant)));
            }
            assertNoUiImports(beansRoot, List.of("DeploymentOutcome.java", "DeploymentRejection.java", "Deployment.java"));
        }

        /** Locks CompositeSolution and AssignmentSolution final with non-public constructors. */
        @Test
        void solutionTypesRemainFinalWithNonPublicConstructorsAndNoRetiredCompletenessCheck() {
            Class<?> assignmentSolution = com.kor.admiralty.beans.AssignmentSolution.class;
            Class<?> compositeSolution = com.kor.admiralty.beans.CompositeSolution.class;

            for (Class<?> solutionType : List.of(assignmentSolution, compositeSolution)) {
                int modifiers = solutionType.getModifiers();
                assertAll(
                        () -> assertTrue(Modifier.isPublic(modifiers)),
                        () -> assertTrue(Modifier.isFinal(modifiers)),
                        () -> assertEquals(List.of(), exposedConstructors(solutionType)),
                        () -> assertEquals(List.of(),
                                declaredMethodsNamed(solutionType, "hasCompleteRosterCardSelection")));
            }
            assertNoUiImports(SOURCE_ROOT.resolve("beans"),
                    List.of("AssignmentSolution.java", "CompositeSolution.java"));
        }

        /** Keeps enums independent of UI, Swing, AWT, JavaFX, beans, io, and lifecycle. */
        @Test
        void domainEnumsDoNotImportUiSwingAwtJavaFxBeansIoOrLifecycle() throws IOException {
            Path enumsRoot = SOURCE_ROOT.resolve("enums");

            assertAll(
                    () -> assertNoImport(enumsRoot, "com.kor.admiralty.ui"),
                    () -> assertNoImport(enumsRoot, "javax.swing"),
                    () -> assertNoImport(enumsRoot, "java.awt"),
                    () -> assertNoImport(enumsRoot, "javafx"),
                    () -> assertNoImport(enumsRoot, "com.kor.admiralty.beans"),
                    () -> assertNoImport(enumsRoot, "com.kor.admiralty.io"),
                    () -> assertNoImport(enumsRoot, "com.kor.admiralty.AppBootstrap"),
                    () -> assertNoImport(enumsRoot, "com.kor.admiralty.AppSession"),
                    () -> assertNoTypeReference(enumsRoot, "AppBootstrap"),
                    () -> assertNoTypeReference(enumsRoot, "AppSession"));
        }

        /** Keeps Rarity free of color lookup and sort-order enums free of comparator methods. */
        @Test
        void rarityAndSortOrderEnumsExcludeRetiredMembers() {
            assertAll(
                    () -> assertEquals(List.of(),
                            declaredMethodsNamed(com.kor.admiralty.enums.Rarity.class, "getColor")),
                    () -> assertEquals(List.of(),
                            declaredMethodsNamed(com.kor.admiralty.enums.ShipSortOrder.class, "comparator")),
                    () -> assertEquals(List.of(),
                            declaredMethodsNamed(com.kor.admiralty.enums.ShipUsageSortOrder.class, "comparator")));
        }

        /** Keeps beans and io free of UI, Swing, AWT, JavaFX, and application lifecycle types. */
        @Test
        void legacyStoreIsAbsentAndLowerLayersDoNotImportUiOrLifecycle() throws IOException {
            Path beansRoot = SOURCE_ROOT.resolve("beans");
            Path ioRoot = SOURCE_ROOT.resolve("io");

            assertAll(
                    () -> assertFalse(Files.exists(SOURCE_ROOT.resolve("io/Datastore.java"))),
                    () -> assertNoImport(beansRoot, "com.kor.admiralty.ui"),
                    () -> assertNoImport(ioRoot, "com.kor.admiralty.ui"),
                    () -> assertNoImport(beansRoot, "javax.swing"),
                    () -> assertNoImport(beansRoot, "java.awt"),
                    () -> assertNoImport(beansRoot, "javafx"),
                    () -> assertNoImport(ioRoot, "javax.swing"),
                    () -> assertNoImport(ioRoot, "java.awt"),
                    () -> assertNoImport(ioRoot, "javafx"),
                    () -> assertNoImport(beansRoot, "com.kor.admiralty.AppBootstrap"),
                    () -> assertNoImport(beansRoot, "com.kor.admiralty.AppSession"),
                    () -> assertNoImport(ioRoot, "com.kor.admiralty.AppBootstrap"),
                    () -> assertNoImport(ioRoot, "com.kor.admiralty.AppSession"),
                    () -> assertNoTypeReference(beansRoot, "AppBootstrap"),
                    () -> assertNoTypeReference(beansRoot, "AppSession"),
                    () -> assertNoTypeReference(ioRoot, "AppBootstrap"),
                    () -> assertNoTypeReference(ioRoot, "AppSession"));
        }

        /** Proves source-closure traversal catches wildcard and fully qualified references while ignoring prose. */
        @Test
        void sourceClosureFindsWildcardAndQualifiedHelpers(@TempDir Path sourceRoot) throws IOException {
            Path root = sourceRoot.resolve("example/module/Root.java");
            Path wildcardHelper = sourceRoot.resolve("example/elsewhere/WildcardHelper.java");
            Path qualifiedHelper = sourceRoot.resolve("example/other/QualifiedHelper.java");
            Path decoy = sourceRoot.resolve("example/elsewhere/Decoy.java");
            for (Path source : List.of(root, wildcardHelper, qualifiedHelper, decoy)) {
                Files.createDirectories(source.getParent());
            }
            Files.writeString(root, """
                    package example.module;
                    import example.elsewhere.*;
                    class Root {
                        WildcardHelper first;
                        example.other.QualifiedHelper second;
                        // Decoy and example.elsewhere.Decoy are documentation only.
                        String label = "example.elsewhere.Decoy";
                    }
                    """);
            Files.writeString(wildcardHelper, "package example.elsewhere; public class WildcardHelper {}");
            Files.writeString(qualifiedHelper, "package example.other; public class QualifiedHelper {}");
            Files.writeString(decoy, "package example.elsewhere; public class Decoy {}");

            assertEquals(Set.of(root, wildcardHelper, qualifiedHelper), reachableProjectSources(sourceRoot, root));
        }

        /** Rejects a public annotation type introduced outside a module's supported seam. */
        @Test
        void publicAnnotationCannotBypassModuleSeamScan(@TempDir Path moduleRoot) throws IOException {
            Files.writeString(moduleRoot.resolve("UnexpectedAnnotation.java"),
                    "package example; public @interface UnexpectedAnnotation {}");

            AssertionError error = assertThrows(AssertionError.class,
                    () -> publicTypesUnder(moduleRoot, Set.of(), "Example"));
            assertTrue(error.getMessage().contains("UnexpectedAnnotation"));
        }
    }

    @Nested
    class PersistenceAndLifecycle {

        /** Verifies JAXB remains confined solely to AdmiralsStore throughout production sources. */
        @Test
        void onlyAdmiralsStoreImportsJaxb() throws IOException {
            assertOnlyFileImports(SOURCE_ROOT, "jakarta.xml.bind", SOURCE_ROOT.resolve("io/AdmiralsStore.java"));
        }

        /** Keeps AdmiralsStore and AdmiralsStoreException final with minimal XML persistence surface. */
        @Test
        void admiralsStoreRemainsFinalWithMinimalXmlPersistenceSurface() {
            Class<?> store = com.kor.admiralty.io.AdmiralsStore.class;
            Class<?> exception = com.kor.admiralty.io.AdmiralsStoreException.class;
            List<String> statefulJaxbFields = Arrays.stream(store.getDeclaredFields())
                    .filter(field -> !field.isSynthetic())
                    .filter(field -> jakarta.xml.bind.Marshaller.class.isAssignableFrom(field.getType())
                            || jakarta.xml.bind.Unmarshaller.class.isAssignableFrom(field.getType()))
                    .map(java.lang.reflect.Field::getName)
                    .sorted()
                    .toList();
            List<String> retiredNestedFileMovers = Arrays.stream(store.getDeclaredClasses())
                    .filter(nested -> !nested.isSynthetic())
                    .map(Class::getSimpleName)
                    .filter("FileMover"::equals)
                    .toList();

            assertAll(
                    () -> assertTrue(Modifier.isFinal(store.getModifiers())),
                    () -> assertTrue(Modifier.isFinal(exception.getModifiers())),
                    () -> assertEquals(List.of("loadOrCreate", "save"), declaredPublicMethods(store)),
                    () -> assertEquals(List.of(), statefulJaxbFields),
                    () -> assertEquals(List.of(), retiredNestedFileMovers),
                    () -> assertEquals(List.of(), declaredMethodsNamed(store, "installWithRollback")));
        }

        /** Limits io's public types to its thirteen agreed seams. */
        @Test
        void ioModuleExposesOnlyItsThirteenNamedPublicSeams() throws IOException {
            Path ioRoot = SOURCE_ROOT.resolve("io");
            Set<String> supportedSeams = Set.of(
                    "AdmiralsStore",
                    "AdmiralsStoreException",
                    "AtomicFileReplacement",
                    "Builder",
                    "ContentWriter",
                    "FailureCategory",
                    "FileMover",
                    "GameData",
                    "GameDataLoadException",
                    "GameDataRefresh",
                    "GameDataRefreshOutcome",
                    "RosterTextTransfer",
                    "Status");
            Set<String> exposedTypes = publicTypesUnder(ioRoot, supportedSeams, "io");

            assertAll(
                    () -> assertEquals(supportedSeams, exposedTypes),
                    () -> assertTrue(Modifier.isFinal(com.kor.admiralty.io.GameDataLoadException.class.getModifiers())));
        }

        /** Keeps RosterTextTransfer final without JAXB, UI, Swing, AWT, or JavaFX imports. */
        @Test
        void rosterTextTransferRemainsAFinalUtilityWithoutJaxbOrUiImports() throws IOException {
            Class<?> transfer = com.kor.admiralty.io.RosterTextTransfer.class;
            Path transferSource = SOURCE_ROOT.resolve("io/RosterTextTransfer.java");

            assertAll(
                    () -> assertTrue(Modifier.isFinal(transfer.getModifiers())),
                    () -> assertEquals(List.of(), exposedConstructors(transfer)),
                    () -> assertEquals(List.of("exportShips", "importShips"), declaredPublicMethods(transfer)),
                    () -> assertNoImport(transferSource, "jakarta.xml.bind"));
            assertNoUiImports(SOURCE_ROOT.resolve("io"), List.of("RosterTextTransfer.java"));
        }

        /** Keeps AtomicFileReplacement final exposing only replace overloads and two functional interfaces. */
        @Test
        void atomicFileReplacementRemainsAFinalUtilityWithoutJaxbOrUiImports()
                throws IOException, NoSuchMethodException {
            Class<?> replacement = com.kor.admiralty.io.AtomicFileReplacement.class;
            Class<?> contentWriter = com.kor.admiralty.io.AtomicFileReplacement.ContentWriter.class;
            Class<?> fileMover = com.kor.admiralty.io.AtomicFileReplacement.FileMover.class;
            Path ioRoot = SOURCE_ROOT.resolve("io");
            List<java.lang.reflect.Method> declaredPublic = Arrays.stream(replacement.getDeclaredMethods())
                    .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                    .toList();
            Set<List<Class<?>>> parameterTypes = declaredPublic.stream()
                    .map(method -> List.of(method.getParameterTypes()))
                    .collect(Collectors.toSet());
            java.lang.reflect.Method writeMethod = contentWriter.getDeclaredMethod("write", java.io.OutputStream.class);
            java.lang.reflect.Method moveMethod = fileMover.getDeclaredMethod(
                    "move", Path.class, Path.class, java.nio.file.CopyOption[].class);

            assertAll(
                    () -> assertTrue(Modifier.isFinal(replacement.getModifiers())),
                    () -> assertEquals(List.of(), exposedConstructors(replacement)),
                    () -> assertEquals(List.of("replace", "replace"), declaredPublicMethods(replacement)),
                    () -> assertTrue(declaredPublic.stream().allMatch(m -> Modifier.isStatic(m.getModifiers()))),
                    () -> assertEquals(
                            Set.of(List.of(Path.class, contentWriter), List.of(Path.class, contentWriter, fileMover)),
                            parameterTypes),
                    () -> assertEquals(List.of("ContentWriter", "FileMover"), exposedNestedTypes(replacement)),
                    () -> assertTrue(Modifier.isPublic(contentWriter.getModifiers())
                            && contentWriter.isInterface()
                            && contentWriter.isAnnotationPresent(FunctionalInterface.class)),
                    () -> assertEquals(void.class, writeMethod.getReturnType()),
                    () -> assertTrue(Modifier.isPublic(fileMover.getModifiers())
                            && fileMover.isInterface()
                            && fileMover.isAnnotationPresent(FunctionalInterface.class)),
                    () -> assertEquals(void.class, moveMethod.getReturnType()),
                    () -> assertTrue(moveMethod.isVarArgs()),
                    () -> assertNoImport(ioRoot.resolve("AtomicFileReplacement.java"), "jakarta.xml.bind"));
            assertNoUiImports(ioRoot, List.of("AtomicFileReplacement.java"));
        }

        /** Verifies GameData Refresh source closure stays independent of UI, Swing, AWT, and JavaFX. */
        @Test
        void gameDataRefreshSourceClosureDoesNotReachUiSwingAwtOrJavaFx() throws IOException {
            Path srcRoot = Path.of("src");
            Path refreshRoot = srcRoot.resolve("com/kor/admiralty/io/GameDataRefresh.java");
            Path uiRoot = srcRoot.resolve("com/kor/admiralty/ui");
            Set<Path> reachableSources = reachableProjectSources(srcRoot, refreshRoot);

            for (Path source : reachableSources) {
                assertFalse(source.startsWith(uiRoot), () -> "GameData Refresh source closure reaches " + source);
                assertNoImport(source, "com.kor.admiralty.ui");
                assertNoImport(source, "javax.swing");
                assertNoImport(source, "java.awt");
                assertNoImport(source, "javafx");
            }
        }

        /** Verifies production GameData Refresh scheduling wiring in AppBootstrap and AppSession. */
        @Test
        void productionLifecycleSchedulesTheConsultedGameDataRefresh() throws IOException {
            Path sessionSource = SOURCE_ROOT.resolve("AppSession.java");
            String bootstrapCode = codeTokensOnly(Files.readString(SOURCE_ROOT.resolve("AppBootstrap.java")));
            String sessionCode = codeTokensOnly(Files.readString(sessionSource));

            Pattern newRefresh = Pattern.compile("\\bnew\\s+GameDataRefresh\\s*\\(");
            long bootstrapRefreshConstructions = newRefresh.matcher(bootstrapCode).results().count();
            var refreshBinding = Pattern.compile("\\bGameDataRefresh\\s+(\\w+)\\s*=\\s*new\\s+GameDataRefresh\\s*\\(")
                    .matcher(bootstrapCode);
            boolean foundRefreshBinding = refreshBinding.find();
            String refreshVariable = foundRefreshBinding ? refreshBinding.group(1) : "";

            var sessionRefreshParam = Pattern.compile(
                    "\\bvoid\\s+scheduleGameDataRefresh\\s*\\(\\s*GameDataRefresh\\s+(\\w+)\\s*\\)")
                    .matcher(sessionCode);
            boolean foundSessionParam = sessionRefreshParam.find();
            String sessionParam = foundSessionParam ? sessionRefreshParam.group(1) : "";

            boolean foundSupplierOverload = Pattern.compile(
                            "\\bvoid\\s+scheduleGameDataRefresh\\s*\\(\\s*Supplier\\s*<\\s*GameDataRefreshOutcome\\s*>\\s+\\w+\\s*\\)")
                    .matcher(sessionCode)
                    .find();

            List<java.lang.reflect.Method> scheduleOverloads = Arrays.stream(AppSession.class.getDeclaredMethods())
                    .filter(method -> !method.isSynthetic() && "scheduleGameDataRefresh".equals(method.getName()))
                    .toList();
            Set<List<Class<?>>> scheduleParameterLists = scheduleOverloads.stream()
                    .map(method -> List.of(method.getParameterTypes()))
                    .collect(Collectors.toSet());

            assertAll(
                    () -> assertTrue(Pattern.compile("\\bAppSession\\s*::\\s*scheduleGameDataRefresh\\b")
                            .matcher(bootstrapCode).find()),
                    () -> assertEquals(1, bootstrapRefreshConstructions),
                    () -> assertTrue(foundRefreshBinding),
                    () -> assertTrue(foundRefreshBinding && Pattern.compile(
                                    "\\bisGameDataRefreshDue\\s*\\(\\s*" + Pattern.quote(refreshVariable) + "\\s*\\)")
                            .matcher(bootstrapCode).find()),
                    () -> assertTrue(foundRefreshBinding && Pattern.compile(
                                    "\\brefreshScheduler\\s*\\.\\s*scheduleGameDataRefresh\\s*\\(\\s*\\w+\\s*,\\s*"
                                            + Pattern.quote(refreshVariable) + "\\s*\\)")
                            .matcher(bootstrapCode).find()),
                    () -> assertTrue(foundSessionParam),
                    () -> assertTrue(foundSupplierOverload),
                    () -> assertTrue(foundSessionParam && Pattern.compile(
                                    "\\bscheduleGameDataRefresh\\s*\\(\\s*" + Pattern.quote(sessionParam) + "\\s*::\\s*refresh\\s*\\)")
                            .matcher(sessionCode).find()),
                    () -> assertTrue(Pattern.compile("\\brefreshExecutor\\s*\\.\\s*execute\\s*\\(")
                            .matcher(sessionCode).find()),
                    () -> assertFalse(Pattern.compile("\\brefreshExecutor\\s*\\.\\s*submit\\s*\\(")
                            .matcher(sessionCode).find()),
                    () -> assertFalse(newRefresh.matcher(sessionCode).find()),
                    () -> assertEquals(2, scheduleOverloads.size()),
                    () -> assertEquals(
                            Set.of(
                                    List.of(com.kor.admiralty.io.GameDataRefresh.class),
                                    List.of(java.util.function.Supplier.class)),
                            scheduleParameterLists),
                    () -> assertTrue(scheduleOverloads.stream().allMatch(method -> {
                        int m = method.getModifiers();
                        return !Modifier.isPublic(m) && !Modifier.isProtected(m) && !Modifier.isPrivate(m);
                    })),
                    () -> assertNoImport(sessionSource, "com.kor.admiralty.ui.workers"),
                    () -> assertNoImport(sessionSource, "javax.swing"),
                    () -> assertNoImport(sessionSource, "java.awt"),
                    () -> assertNoImport(sessionSource, "javafx"),
                    () -> assertNoTypeReference(sessionSource, "UpdateDataFiles"),
                    () -> assertNoTypeReference(sessionSource, "SwingWorker"));
        }

        /** Keeps AppBootstrap & AppSession FX-free with no legacy bootstrap() or public internal seams. */
        @Test
        void appBootstrapAndAppSessionRemainFxFreeWithPackagePrivateInternalSeams() throws IOException {
            Class<?> bootstrap = AppBootstrap.class;
            List<Path> productionSources = javaSourcesUnder(SOURCE_ROOT);
            Map<String, Class<?>> nestedTypes = Arrays.stream(bootstrap.getDeclaredClasses())
                    .collect(Collectors.toMap(Class::getSimpleName, type -> type));

            assertAll(
                    () -> assertEquals(List.of(), declaredMethodsNamed(bootstrap, "bootstrap")),
                    () -> assertFalse(nestedTypes.containsKey("BackgroundJobs")),
                    () -> assertEquals(0, countSourcesDeclaringType(productionSources, "BackgroundJobs")),
                    () -> assertEquals(List.of(), exposedNestedTypes(bootstrap)),
                    () -> assertPackagePrivateNestedType(nestedTypes, "FreshnessChecks"),
                    () -> assertPackagePrivateNestedType(nestedTypes, "ArtworkOpener"),
                    () -> assertPackagePrivateNestedType(nestedTypes, "RefreshScheduler"),
                    () -> assertNoImport(SOURCE_ROOT.resolve("AppBootstrap.java"), "javafx"),
                    () -> assertNoImport(SOURCE_ROOT.resolve("AppSession.java"), "javafx"));
        }

        /** Keeps AppSession final with its exact six public methods and no static mutable state. */
        @Test
        void appSessionRemainsFinalWithSixPublicMethodsAndPackagePrivateAdmiralsSaver() {
            Class<?> session = AppSession.class;
            List<String> mutableStaticFields = Arrays.stream(session.getDeclaredFields())
                    .filter(field -> !field.isSynthetic()
                            && Modifier.isStatic(field.getModifiers())
                            && !Modifier.isFinal(field.getModifiers()))
                    .map(java.lang.reflect.Field::getName)
                    .sorted()
                    .toList();
            Map<String, Class<?>> nestedTypes = Arrays.stream(session.getDeclaredClasses())
                    .collect(Collectors.toMap(Class::getSimpleName, type -> type));

            assertAll(
                    () -> assertTrue(Modifier.isFinal(session.getModifiers())),
                    () -> assertEquals(List.of(), exposedConstructors(session)),
                    () -> assertEquals(
                            List.of("admirals", "close", "dataDirectory", "gameData", "saveAndClose", "shipArtwork"),
                            declaredPublicMethods(session)),
                    () -> assertEquals(List.of(), mutableStaticFields),
                    () -> assertEquals(List.of(), declaredMethodsNamed(session, "admiralsStore")),
                    () -> assertPackagePrivateNestedType(nestedTypes, "AdmiralsSaver"));
        }

        /** Locks Globals final without UI imports or retired/preferences filenames, and AppBootstrapException final. */
        @Test
        void globalsAndAppBootstrapExceptionRemainSealedAndUiFree() throws IOException, NoSuchFieldException {
            Path globalsSource = SOURCE_ROOT.resolve("Globals.java");
            java.lang.reflect.Field debugField = Globals.class.getDeclaredField("DEBUG");
            int debugModifiers = debugField.getModifiers();
            List<java.lang.reflect.Constructor<?>> globalsConstructors = Arrays.stream(Globals.class.getDeclaredConstructors())
                    .filter(constructor -> !constructor.isSynthetic())
                    .toList();
            Set<String> forbiddenGlobalsConstants = Set.of(
                    "FILENAME_SHIPCACHE",
                    "FILENAME_EVENTS",
                    "FILENAME_ASSIGNMENTS",
                    "FILENAME_RENAMED",
                    "FILENAME_TRAITS",
                    "FILENAME_HASHES",
                    "FILENAME_PREFERENCES");
            List<String> declaredForbidden = Arrays.stream(Globals.class.getDeclaredFields())
                    .map(java.lang.reflect.Field::getName)
                    .filter(forbiddenGlobalsConstants::contains)
                    .sorted()
                    .toList();

            assertAll(
                    () -> assertTrue(Modifier.isPublic(Globals.class.getModifiers())),
                    () -> assertTrue(Modifier.isFinal(Globals.class.getModifiers())),
                    () -> assertEquals(List.of(), exposedConstructors(Globals.class)),
                    () -> assertEquals(1, globalsConstructors.size()),
                    () -> assertTrue(Modifier.isPrivate(globalsConstructors.getFirst().getModifiers())),
                    () -> assertTrue(Modifier.isPublic(debugModifiers)
                            && Modifier.isStatic(debugModifiers)
                            && Modifier.isFinal(debugModifiers)
                            && debugField.getType() == boolean.class),
                    () -> assertEquals(List.of(), declaredForbidden,
                            "Globals must not declare retired GameData filenames or FILENAME_PREFERENCES"),
                    () -> assertTrue(Modifier.isPublic(AppBootstrapException.class.getModifiers())),
                    () -> assertTrue(Modifier.isFinal(AppBootstrapException.class.getModifiers())),
                    () -> assertNoImport(globalsSource, "javax.swing"),
                    () -> assertNoImport(globalsSource, "java.awt"),
                    () -> assertNoImport(globalsSource, "javafx"));
        }

        /** Locks GameDataValidator headless seam and bans legacy ui.DataValidator. */
        @Test
        void gameDataValidatorLocksHeadlessSeamAndRetiresLegacyUiDataValidator()
                throws IOException, NoSuchMethodException {
            Path validatorSource = SOURCE_ROOT.resolve("GameDataValidator.java");
            List<Path> productionSources = javaSourcesUnder(SOURCE_ROOT);
            Class<?> validator = GameDataValidator.class;
            Class<?> missingShipImage = GameDataValidator.MissingShipImage.class;
            Class<?> validationReport = GameDataValidator.ValidationReport.class;
            List<java.lang.reflect.Constructor<?>> validatorConstructors = Arrays.stream(validator.getDeclaredConstructors())
                    .filter(c -> !c.isSynthetic()).toList();
            List<String> mutableStaticFields = Arrays.stream(validator.getDeclaredFields())
                    .filter(f -> !f.isSynthetic() && Modifier.isStatic(f.getModifiers()) && !Modifier.isFinal(f.getModifiers()))
                    .map(java.lang.reflect.Field::getName).sorted().toList();
            Map<String, Class<?>> nestedTypes = Arrays.stream(validator.getDeclaredClasses())
                    .filter(n -> !n.isSynthetic()).collect(Collectors.toMap(Class::getSimpleName, t -> t));
            java.lang.reflect.Method mainMethod = validator.getDeclaredMethod("main", String[].class);
            java.lang.reflect.Method validateMethod = validator.getDeclaredMethod(
                    "validate", com.kor.admiralty.io.GameData.class, Path.class);
            java.lang.reflect.Method hasFindingsMethod = validationReport.getDeclaredMethod("hasFindings");

            assertAll(
                    () -> assertFalse(Files.exists(SOURCE_ROOT.resolve("ui/DataValidator.java"))),
                    () -> assertEquals(0L, countSourcesDeclaringType(productionSources, "DataValidator")),
                    () -> assertNoTypeReference(SOURCE_ROOT, "DataValidator"),
                    () -> assertThrows(ClassNotFoundException.class,
                            () -> Class.forName("com.kor.admiralty.ui.DataValidator")),
                    () -> assertTrue(Modifier.isPublic(validator.getModifiers()) && Modifier.isFinal(validator.getModifiers())),
                    () -> assertEquals(List.of(), exposedConstructors(validator)),
                    () -> assertEquals(1, validatorConstructors.size()),
                    () -> assertTrue(Modifier.isPrivate(validatorConstructors.getFirst().getModifiers())),
                    () -> assertEquals(List.of(), exposedFields(validator)),
                    () -> assertEquals(List.of(), mutableStaticFields),
                    () -> assertEquals(List.of("main", "validate"), declaredPublicMethods(validator)),
                    () -> assertEquals(List.of(), declaredProtectedMethods(validator)),
                    () -> assertEquals(List.of("MissingShipImage", "ValidationReport"), exposedNestedTypes(validator)),
                    () -> assertTrue(Modifier.isPublic(mainMethod.getModifiers())
                            && Modifier.isStatic(mainMethod.getModifiers())
                            && mainMethod.getReturnType() == void.class),
                    () -> assertTrue(Modifier.isPublic(validateMethod.getModifiers())
                            && Modifier.isStatic(validateMethod.getModifiers())
                            && validateMethod.getReturnType() == validationReport),
                    () -> assertTrue(Modifier.isPublic(missingShipImage.getModifiers())
                            && Modifier.isFinal(missingShipImage.getModifiers())
                            && missingShipImage.isRecord()),
                    () -> assertTrue(Modifier.isPublic(validationReport.getModifiers())
                            && Modifier.isFinal(validationReport.getModifiers())
                            && validationReport.isRecord()),
                    () -> assertTrue(Modifier.isPublic(hasFindingsMethod.getModifiers())
                            && !Modifier.isStatic(hasFindingsMethod.getModifiers())
                            && hasFindingsMethod.getReturnType() == boolean.class),
                    () -> assertPackagePrivateNestedType(nestedTypes, "BootstrapProvider"),
                    () -> assertPackagePrivateNestedType(nestedTypes, "DirectoryProbe"),
                    () -> assertNoImport(validatorSource, "com.kor.admiralty.ui"),
                    () -> assertNoImport(validatorSource, "javax.swing"),
                    () -> assertNoImport(validatorSource, "java.awt"),
                    () -> assertNoImport(validatorSource, "javafx"),
                    () -> assertNoTypeReference(validatorSource, "AppSession"),
                    () -> assertNoTypeReference(validatorSource, "AdmiralsStore"),
                    () -> assertNoTypeReference(validatorSource, "ShipArtwork"),
                    () -> assertNoTypeReference(validatorSource, "GameDataRefresh"));
        }

        /** Verifies production sources standardize on System.Logger instead of java.util.logging. */
        @Test
        void productionSourcesDoNotImportJavaUtilLogging() throws IOException {
            assertNoImport(SOURCE_ROOT, "java.util.logging");
        }
    }

    @Nested
    class ShipArtworkModule {

        /** Locks ShipArtwork's three public seams, three public methods, and ReadOnlyObjectProperty return type. */
        @Test
        void shipArtworkModuleExposesOnlyItsNamedSeams() throws IOException, NoSuchMethodException {
            Path moduleRoot = SOURCE_ROOT.resolve("ui/artwork");
            Set<String> entryPoints = Set.of("ShipArtwork", "Presentation", "ShipArtworkTool");
            Set<String> exposedTypes = publicTypesUnder(moduleRoot, entryPoints, "Ship Artwork");

            Class<?> artwork = com.kor.admiralty.ui.artwork.ShipArtwork.class;
            List<java.lang.reflect.Method> publicMethods = Arrays.stream(artwork.getDeclaredMethods())
                    .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                    .toList();
            Set<String> applicationMethods = publicMethods.stream()
                    .map(java.lang.reflect.Method::getName)
                    .collect(Collectors.toSet());
            java.lang.reflect.Method forShipMethod = artwork.getDeclaredMethod(
                    "forShip",
                    com.kor.admiralty.beans.Ship.class,
                    com.kor.admiralty.ui.artwork.ShipArtwork.Presentation.class);

            assertAll(
                    () -> assertEquals(entryPoints, exposedTypes),
                    () -> assertEquals(Set.of("open", "forShip", "close"), applicationMethods),
                    () -> assertEquals(4, publicMethods.size(),
                            "Only open(3-arg), open(4-arg), forShip, and close are public"),
                    () -> assertEquals(
                            Set.of(
                                    com.kor.admiralty.ui.artwork.ShipArtwork.Presentation.GENERIC,
                                    com.kor.admiralty.ui.artwork.ShipArtwork.Presentation.LOCAL_SPECIFIC,
                                    com.kor.admiralty.ui.artwork.ShipArtwork.Presentation.SPECIFIC),
                            Set.of(com.kor.admiralty.ui.artwork.ShipArtwork.Presentation.values())),
                    () -> assertSame(javafx.beans.property.ReadOnlyObjectProperty.class,
                            forShipMethod.getReturnType(),
                            "ShipArtwork.forShip must return ReadOnlyObjectProperty<Image>"),
                    () -> assertEquals(List.of(), exposedConstructors(artwork)));

            Pattern operatorTool = Pattern.compile("\\bShipArtworkTool\\b");
            for (Path source : javaSourcesUnder(SOURCE_ROOT)) {
                if (!source.startsWith(moduleRoot)) {
                    assertFalse(operatorTool.matcher(codeTokensOnly(Files.readString(source))).find(),
                            () -> "Application source calls the operator seam: " + source);
                }
            }
        }

        /**
         * Locks headless ShipArtworkCore, all engine helpers, and ShipArtworkTool free of
         * Swing/JavaFX/facade coupling, locks FxArtworkHandle package-private final,
         * keeps ui.artwork free of ui.resources, and verifies ArtworkHandle is retired.
         */
        @Test
        void headlessCoreToolAndFxHandleFollowAdr0008Boundaries()
                throws IOException, ClassNotFoundException {
            Path moduleRoot = SOURCE_ROOT.resolve("ui/artwork");
            Class<?> core = Class.forName("com.kor.admiralty.ui.artwork.ShipArtworkCore");
            Class<?> fxHandle = Class.forName("com.kor.admiralty.ui.artwork.FxArtworkHandle");
            List<String> headlessSources = List.of(
                    "ShipArtworkCore.java",
                    "ArtworkComposition.java",
                    "ArtworkPng.java",
                    "ArtworkTiming.java",
                    "GithubArtwork.java",
                    "LegacyArtworkMigration.java",
                    "ShipArtworkArchive.java",
                    "ShipArtworkTool.java");

            assertPackagePrivateFinalType(core, Set.of("close"));
            assertPackagePrivateFinalType(fxHandle);
            assertNoImport(moduleRoot, "com.kor.admiralty.ui.resources");

            for (String fileName : headlessSources) {
                Path source = moduleRoot.resolve(fileName);
                assertAll(
                        () -> assertTrue(Files.isRegularFile(source), () -> "Missing headless artwork source: " + source),
                        () -> assertNoImport(source, "javax.swing"),
                        () -> assertNoImport(source, "javafx"),
                        () -> assertNoImport(source, "com.kor.admiralty.ui.artwork.ShipArtwork"),
                        () -> assertNoTypeReference(source, "ShipArtwork"),
                        () -> assertNoTypeReference(source, "FxArtworkHandle"),
                        () -> assertNoTypeReference(source, "ArtworkHandle"));
            }

            Path facadeSource = moduleRoot.resolve("ShipArtwork.java");
            for (String engineHelper : List.of(
                    "ArtworkComposition", "ArtworkPng", "ArtworkTiming",
                    "GithubArtwork", "LegacyArtworkMigration", "ShipArtworkArchive")) {
                assertNoTypeReference(facadeSource, engineHelper);
            }

            assertAll(
                    () -> assertFalse(Files.exists(moduleRoot.resolve("ArtworkHandle.java")),
                            "Retired ArtworkHandle.java must remain deleted"),
                    () -> assertThrows(ClassNotFoundException.class,
                            () -> Class.forName("com.kor.admiralty.ui.artwork.ArtworkHandle")));
        }

        /** Ensures ShipArtworkArchive delegates single-file replacement to AtomicFileReplacement. */
        @Test
        void shipArtworkArchiveDelegatesSingleFileReplacementWithoutLocalDuplication()
                throws ClassNotFoundException {
            Class<?> archive = Class.forName("com.kor.admiralty.ui.artwork.ShipArtworkArchive");
            List<String> retiredNestedFileMovers = Arrays.stream(archive.getDeclaredClasses())
                    .filter(nested -> !nested.isSynthetic())
                    .map(Class::getSimpleName)
                    .filter("FileMover"::equals)
                    .toList();
            Set<String> retiredFilenameConstants = Set.of("REPLACEMENT_FILENAME", "BACKUP_FILENAME");
            List<String> declaredRetiredFields = Arrays.stream(archive.getDeclaredFields())
                    .filter(field -> !field.isSynthetic())
                    .map(java.lang.reflect.Field::getName)
                    .filter(retiredFilenameConstants::contains)
                    .sorted()
                    .toList();

            assertAll(
                    () -> assertEquals(List.of(), retiredNestedFileMovers),
                    () -> assertEquals(List.of(), declaredMethodsNamed(archive, "installWithRollback")),
                    () -> assertEquals(List.of(), declaredRetiredFields));
        }
    }

    @Nested
    class ShipFilterModule {

        /** Keeps headless ShipFilter & ShipFilters inside ui.shipfilter + domain packages without Swing/AWT/JavaFX. */
        @Test
        void headlessShipFilterImplementationStaysInsideItsModule() throws IOException {
            Path srcRoot = Path.of("src");
            Path projectRoot = srcRoot.resolve("com/kor/admiralty");
            Path moduleRoot = projectRoot.resolve("ui/shipfilter");
            Set<Path> domainPackages = Set.of(projectRoot.resolve("beans"), projectRoot.resolve("enums"));
            for (String entryPoint : List.of("ShipFilter.java", "ShipFilters.java")) {
                for (Path source : reachableProjectSources(srcRoot, moduleRoot.resolve(entryPoint), domainPackages)) {
                    assertTrue(source.startsWith(moduleRoot)
                                    || domainPackages.stream().anyMatch(source::startsWith),
                            () -> "Headless Ship Filter reaches outside its module: " + source);
                    if (source.startsWith(moduleRoot)) {
                        assertNoImport(source, "javax.swing");
                        assertNoImport(source, "java.awt");
                        assertNoImport(source, "javafx");
                    }
                }
            }
        }

        /**
         * Locks ui.shipfilter's four named public seams, verifies package-private
         * final ShipDetailsView, and keeps ShipFilterView/ShipFilterViews source
         * closures strictly inside approved UI/domain packages.
         */
        @Test
        void shipFilterModuleExposesOnlyItsNamedPublicSeams() throws IOException, ClassNotFoundException {
            Path srcRoot = Path.of("src");
            Path projectRoot = srcRoot.resolve("com/kor/admiralty");
            Path moduleRoot = projectRoot.resolve("ui/shipfilter");
            Set<String> entryPoints = Set.of("ShipFilter", "ShipFilters", "ShipFilterView", "ShipFilterViews");

            Class<?> filterView = com.kor.admiralty.ui.shipfilter.ShipFilterView.class;
            Class<?> filterViews = com.kor.admiralty.ui.shipfilter.ShipFilterViews.class;
            Class<?> detailsView = Class.forName("com.kor.admiralty.ui.shipfilter.ShipDetailsView");

            assertAll(
                    () -> assertEquals(entryPoints, publicTypesUnder(moduleRoot, entryPoints, "Ship Filter")),
                    () -> assertTrue(Modifier.isPublic(filterView.getModifiers())
                            && Modifier.isFinal(filterView.getModifiers())),
                    () -> assertEquals(List.of(), exposedConstructors(filterView),
                            "ShipFilterView must only be constructed via ShipFilterViews"),
                    () -> assertTrue(Modifier.isPublic(filterViews.getModifiers())
                            && Modifier.isFinal(filterViews.getModifiers())),
                    () -> assertPackagePrivateFinalType(detailsView));

            Set<Path> allowedExternalPackages = Set.of(
                    projectRoot.resolve("beans"),
                    projectRoot.resolve("enums"),
                    projectRoot.resolve("ui/artwork"),
                    projectRoot.resolve("ui/cards"),
                    projectRoot.resolve("ui/resources"));
            for (String entryPoint : List.of("ShipFilterView.java", "ShipFilterViews.java")) {
                for (Path source : reachableProjectSources(
                        srcRoot, moduleRoot.resolve(entryPoint), allowedExternalPackages)) {
                    assertTrue(source.startsWith(moduleRoot)
                                    || allowedExternalPackages.stream().anyMatch(source::startsWith),
                            () -> "Ship Filter UI reaches outside its approved closure: " + source);
                }
            }
            assertAll(
                    () -> assertNoImport(moduleRoot, "org.commonmark"),
                    () -> assertNoImport(moduleRoot, "com.kor.admiralty.io"),
                    () -> assertNoTypeReference(moduleRoot, "AdmiraltyConsole"),
                    () -> assertNoTypeReference(moduleRoot, "AppSession"),
                    () -> assertNoTypeReference(moduleRoot, "AppBootstrap"),
                    () -> assertNoTypeReference(moduleRoot, "AdmiralsStore"));
        }
    }

    @Nested
    class JavaFxUiModules {

        /**
         * Locks com.kor.admiralty.ui.workspace to AdmiralWorkspace as its sole
         * public final seam, verifies package-private final AssignmentEditor,
         * ComboBoxAutoCompletion, child views, FX-free projection/formatter types,
         * pure value-based AdmiralWorkspaceDialogs, and bounds the source closure.
         */
        @Test
        void uiWorkspaceLocksSolePublicAdmiralWorkspaceAndInternalizesEditorAndAutoCompletion()
                throws IOException, ClassNotFoundException {
            Path srcRoot = Path.of("src");
            Path projectRoot = srcRoot.resolve("com/kor/admiralty");
            Path workspaceRoot = projectRoot.resolve("ui/workspace");
            Set<String> expectedPublic = Set.of("AdmiralWorkspace");

            Class<?> workspace = com.kor.admiralty.ui.workspace.AdmiralWorkspace.class;
            Class<?> workspaceView = Class.forName("com.kor.admiralty.ui.workspace.AdmiralWorkspaceView");
            Class<?> workspaceActions = Class.forName("com.kor.admiralty.ui.workspace.AdmiralWorkspaceActions");
            Class<?> workspaceDialogs = Class.forName("com.kor.admiralty.ui.workspace.AdmiralWorkspaceDialogs");
            Class<?> formatter = Class.forName("com.kor.admiralty.ui.workspace.DeploymentMessageFormatter");
            Class<?> assignmentEditor = Class.forName("com.kor.admiralty.ui.workspace.AssignmentEditor");
            Class<?> autoCompletion = Class.forName("com.kor.admiralty.ui.workspace.ComboBoxAutoCompletion");

            int workspaceModifiers = workspace.getModifiers();
            int dialogsModifiers = workspaceDialogs.getModifiers();
            List<java.lang.reflect.Constructor<?>> workspaceConstructors = Arrays.stream(
                            workspace.getDeclaredConstructors())
                    .filter(constructor -> !constructor.isSynthetic())
                    .toList();
            List<java.lang.reflect.Constructor<?>> publicWorkspaceConstructors = workspaceConstructors.stream()
                    .filter(constructor -> Modifier.isPublic(constructor.getModifiers()))
                    .toList();
            List<java.lang.reflect.Constructor<?>> packagePrivateWorkspaceConstructors = workspaceConstructors.stream()
                    .filter(constructor -> !Modifier.isPublic(constructor.getModifiers())
                            && !Modifier.isProtected(constructor.getModifiers())
                            && !Modifier.isPrivate(constructor.getModifiers()))
                    .toList();

            List<String> fileUsingDialogMethods = Arrays.stream(workspaceDialogs.getDeclaredMethods())
                    .filter(method -> !method.isSynthetic() && !Modifier.isStatic(method.getModifiers()))
                    .filter(method -> method.getReturnType() == java.io.File.class
                            || Arrays.asList(method.getParameterTypes()).contains(java.io.File.class))
                    .map(java.lang.reflect.Method::getName)
                    .toList();

            Set<String> retiredEditorMethods = Set.of(
                    "hasAssignmentView", "setAssignmentView",
                    "setShip1", "setShip2", "setShip3",
                    "clearAssignment", "clearSolutions", "clearShips");
            List<String> declaredRetiredEditorMethods = Arrays.stream(assignmentEditor.getDeclaredMethods())
                    .filter(method -> !method.isSynthetic())
                    .map(java.lang.reflect.Method::getName)
                    .filter(retiredEditorMethods::contains)
                    .toList();

            Path viewSource = workspaceRoot.resolve("AdmiralWorkspaceView.java");
            Path formatterSource = workspaceRoot.resolve("DeploymentMessageFormatter.java");
            Path editorSource = workspaceRoot.resolve("AssignmentEditor.java");
            String formatterRaw = Files.readString(formatterSource);

            assertAll(
                    () -> assertEquals(expectedPublic, publicTypesUnder(workspaceRoot, expectedPublic, "ui.workspace")),
                    () -> assertTrue(Modifier.isPublic(workspaceModifiers) && Modifier.isFinal(workspaceModifiers)),
                    () -> assertSame(javafx.scene.layout.BorderPane.class, workspace.getSuperclass()),
                    () -> assertFalse(java.beans.PropertyChangeListener.class.isAssignableFrom(workspace),
                            "AdmiralWorkspace must not implement PropertyChangeListener"),
                    () -> assertFalse(com.kor.admiralty.beans.RosterChangeListener.class.isAssignableFrom(workspace),
                            "AdmiralWorkspace must not implement RosterChangeListener"),
                    () -> assertEquals(2, workspaceConstructors.size()),
                    () -> assertEquals(1, publicWorkspaceConstructors.size()),
                    () -> assertEquals(1, packagePrivateWorkspaceConstructors.size()),
                    () -> assertTrue(packagePrivateWorkspaceConstructors.size() == 1
                                    && Arrays.asList(packagePrivateWorkspaceConstructors.getFirst().getParameterTypes())
                                            .contains(workspaceDialogs),
                            "AdmiralWorkspace package-private constructor must accept AdmiralWorkspaceDialogs"),
                    () -> assertEquals(List.of("dispose", "focusNameField"), declaredPublicMethods(workspace)),
                    () -> assertEquals(List.of(), declaredProtectedMethods(workspace)),
                    () -> assertEquals(List.of(), exposedFields(workspace)),
                    () -> assertTrue(workspaceView.isRecord() && Modifier.isFinal(workspaceView.getModifiers())
                            && !Modifier.isPublic(workspaceView.getModifiers())),
                    () -> assertNoImport(viewSource, "javafx"),
                    () -> assertPackagePrivateFinalType(formatter),
                    () -> assertNoImport(formatterSource, "javafx"),
                    () -> assertFalse(formatterRaw.contains("<html"),
                            "DeploymentMessageFormatter must emit plain text, not Swing HTML"),
                    () -> assertFalse(formatterRaw.contains("<li>"),
                            "DeploymentMessageFormatter must emit plain text, not Swing HTML"),
                    () -> assertPackagePrivateFinalType(workspaceActions),
                    () -> assertTrue(workspaceDialogs.isInterface()
                            && !Modifier.isPublic(dialogsModifiers)
                            && !Modifier.isProtected(dialogsModifiers)
                            && !Modifier.isPrivate(dialogsModifiers)),
                    () -> assertEquals(List.of(), fileUsingDialogMethods,
                            "AdmiralWorkspaceDialogs methods must use Path/Optional<Path>, not java.io.File"),
                    () -> assertPackagePrivateFinalType(assignmentEditor),
                    () -> assertFalse(java.beans.PropertyChangeListener.class.isAssignableFrom(assignmentEditor)),
                    () -> assertFalse(com.kor.admiralty.beans.RosterChangeListener.class.isAssignableFrom(assignmentEditor)),
                    () -> assertEquals(List.of(), declaredRetiredEditorMethods),
                    () -> assertFalse(codeTokensOnly(Files.readString(editorSource)).contains("DEBUG"),
                            "AssignmentEditor must retire legacy Globals.DEBUG score presentation"),
                    () -> assertPackagePrivateFinalType(autoCompletion),
                    () -> assertThrows(ClassNotFoundException.class,
                            () -> Class.forName("com.kor.admiralty.ui.ComboBoxAutoCompletion")));

            Set<String> interactiveChildViews = Set.of(
                    "ShipRosterView",
                    "OneTimeShipView",
                    "AssignmentSelectionView");
            for (String childName : List.of(
                    "ShipRosterView",
                    "OneTimeShipView",
                    "AssignmentSelectionView",
                    "StarshipTraitsView")) {
                Class<?> childView = Class.forName("com.kor.admiralty.ui.workspace." + childName);
                List<String> nestedActionsTypes = Arrays.stream(childView.getDeclaredClasses())
                        .map(Class::getSimpleName)
                        .filter("Actions"::equals)
                        .toList();
                assertAll(
                        () -> assertPackagePrivateFinalType(childView),
                        () -> assertEquals(List.of(), nestedActionsTypes,
                                () -> childName + " must not declare a nested Actions type"));
                if (interactiveChildViews.contains(childName)) {
                    List<java.lang.reflect.Constructor<?>> childConstructors = Arrays.stream(
                                    childView.getDeclaredConstructors())
                            .filter(constructor -> !constructor.isSynthetic())
                            .toList();
                    assertEquals(1, childConstructors.size(), () -> childName + " must declare one constructor");
                    Class<?>[] parameterTypes = childConstructors.getFirst().getParameterTypes();
                    assertAll(
                            () -> assertEquals(workspaceDialogs, parameterTypes[parameterTypes.length - 2],
                                    () -> childName + " must accept AdmiralWorkspaceDialogs as penultimate parameter"),
                            () -> assertEquals(workspaceActions, parameterTypes[parameterTypes.length - 1],
                                    () -> childName + " must accept AdmiralWorkspaceActions as final parameter"));
                }
            }

            Path globalsSource = projectRoot.resolve("Globals.java");
            Set<Path> allowedExternalPackages = Set.of(
                    projectRoot.resolve("beans"),
                    projectRoot.resolve("enums"),
                    projectRoot.resolve("io"),
                    projectRoot.resolve("ui/artwork"),
                    projectRoot.resolve("ui/cards"),
                    projectRoot.resolve("ui/shipfilter"),
                    projectRoot.resolve("ui/resources"));
            for (Path source : reachableProjectSources(
                    srcRoot, workspaceRoot.resolve("AdmiralWorkspace.java"), allowedExternalPackages)) {
                assertTrue(source.startsWith(workspaceRoot)
                                || source.equals(globalsSource)
                                || allowedExternalPackages.stream().anyMatch(source::startsWith),
                        () -> "ui.workspace reaches outside its approved closure: " + source);
            }
            assertAll(
                    () -> assertNoImport(workspaceRoot, "org.commonmark"),
                    () -> assertNoImport(workspaceRoot, "jakarta.xml.bind"),
                    () -> assertNoTypeReference(workspaceRoot, "App"),
                    () -> assertNoTypeReference(workspaceRoot, "AdmiraltyConsole"),
                    () -> assertNoTypeReference(workspaceRoot, "AppSession"),
                    () -> assertNoTypeReference(workspaceRoot, "AppBootstrap"),
                    () -> assertNoTypeReference(workspaceRoot, "AdmiralsStore"));
        }

        /**
         * Locks com.kor.admiralty.ui.cards to {ShipCardView, ShipCardCells}, locks
         * package-private final card helpers, keeps StarshipTraitMarkdown JavaFX-free
         * as the sole production owner of org.commonmark, and bounds ui.cards's source closure.
         */
        @Test
        void uiCardsLocksTwoPublicSeamsAndConfinesCommonMarkToFxFreeStarshipTraitMarkdown()
                throws IOException, ClassNotFoundException {
            Path srcRoot = Path.of("src");
            Path projectRoot = srcRoot.resolve("com/kor/admiralty");
            Path cardsRoot = projectRoot.resolve("ui/cards");
            Path markdownSource = cardsRoot.resolve("StarshipTraitMarkdown.java");
            Set<String> expectedPublic = Set.of("ShipCardView", "ShipCardCells");

            Class<?> cardView = com.kor.admiralty.ui.cards.ShipCardView.class;
            Class<?> cardCells = com.kor.admiralty.ui.cards.ShipCardCells.class;
            Class<?> presentation = Class.forName("com.kor.admiralty.ui.cards.RosterCardPresentation");
            Class<?> artworkBinding = Class.forName("com.kor.admiralty.ui.cards.ShipArtworkBinding");
            Class<?> markdown = Class.forName("com.kor.admiralty.ui.cards.StarshipTraitMarkdown");
            Class<?> traitTextFlow = Class.forName("com.kor.admiralty.ui.cards.StarshipTraitTextFlow");

            assertAll(
                    () -> assertEquals(expectedPublic, publicTypesUnder(cardsRoot, expectedPublic, "ui.cards")),
                    () -> assertTrue(Modifier.isPublic(cardView.getModifiers())
                            && Modifier.isFinal(cardView.getModifiers())),
                    () -> assertTrue(Modifier.isPublic(cardCells.getModifiers())
                            && Modifier.isFinal(cardCells.getModifiers())),
                    () -> assertEquals(List.of(), exposedConstructors(cardCells),
                            "ShipCardCells must be a static factory utility"),
                    () -> assertPackagePrivateFinalType(presentation),
                    () -> assertPackagePrivateFinalType(artworkBinding),
                    () -> assertPackagePrivateFinalType(markdown),
                    () -> assertPackagePrivateFinalType(traitTextFlow),
                    () -> assertTrue(Files.isRegularFile(markdownSource)),
                    () -> assertNoImport(markdownSource, "javafx"),
                    () -> assertNoImport(markdownSource, "javax.swing"),
                    () -> assertNoImport(markdownSource, "java.awt"),
                    () -> assertFalse(codeTokensOnly(Files.readString(markdownSource)).contains("javafx"),
                            "StarshipTraitMarkdown must remain completely JavaFX-free"),
                    () -> assertOnlyFileImports(SOURCE_ROOT, "org.commonmark", markdownSource));

            Pattern qualifiedCommonMark = Pattern.compile("\\borg\\s*\\.\\s*commonmark\\b");
            for (Path source : javaSourcesUnder(SOURCE_ROOT)) {
                if (!source.equals(markdownSource)) {
                    assertFalse(qualifiedCommonMark.matcher(codeTokensOnly(Files.readString(source))).find(),
                            () -> "Only StarshipTraitMarkdown may reference org.commonmark: " + source);
                }
            }

            Set<Path> allowedExternalPackages = Set.of(
                    projectRoot.resolve("beans"),
                    projectRoot.resolve("enums"),
                    projectRoot.resolve("ui/artwork"),
                    projectRoot.resolve("ui/resources"));
            for (String entryPoint : List.of("ShipCardView.java", "ShipCardCells.java")) {
                for (Path source : reachableProjectSources(
                        srcRoot, cardsRoot.resolve(entryPoint), allowedExternalPackages)) {
                    assertTrue(source.startsWith(cardsRoot)
                                    || allowedExternalPackages.stream().anyMatch(source::startsWith),
                            () -> "ui.cards reaches outside its approved closure: " + source);
                }
            }
            assertAll(
                    () -> assertNoImport(cardsRoot, "com.kor.admiralty.ui.shipfilter"),
                    () -> assertNoImport(cardsRoot, "com.kor.admiralty.io"),
                    () -> assertNoTypeReference(cardsRoot, "AdmiraltyConsole"),
                    () -> assertNoTypeReference(cardsRoot, "AppSession"),
                    () -> assertNoTypeReference(cardsRoot, "AppBootstrap"),
                    () -> assertNoTypeReference(cardsRoot, "AdmiralsStore"));
        }

        /**
         * Locks com.kor.admiralty.ui.resources to {Strings, FxThread, FluentIcon, UiImages},
         * verifies zero eager Image/Toolkit static initialization in UiImages and FluentIcon,
         * verifies fluent-overrides.css is clean of prototype rules, verifies retired Strings
         * constants/Swing/Images/18 chrome PNGs remain absent.
         */
        @Test
        void uiResourcesLocksFourPublicSeamsLazyImagesCleanStringsAndRetiredChromePngs()
                throws IOException, ClassNotFoundException, NoSuchMethodException {
            Path resourcesRoot = SOURCE_ROOT.resolve("ui/resources");
            Set<String> expectedTopLevel = Set.of("Strings", "FxThread", "FluentIcon", "UiImages");
            Set<String> expectedStringsNamespaces = Set.of(
                    "AdmiraltyConsole",
                    "ShipUsage",
                    "AdmiralWorkspace",
                    "AssignmentEditor",
                    "ShipDetails",
                    "ShipFilter",
                    "ErrorDialog");
            Set<String> allowedPublicDeclarations = new HashSet<>(expectedTopLevel);
            allowedPublicDeclarations.addAll(expectedStringsNamespaces);

            Set<String> exposed = publicTypesUnder(resourcesRoot, allowedPublicDeclarations, "ui.resources");
            assertEquals(allowedPublicDeclarations, exposed,
                    "ui.resources must expose only {Strings (+7 namespaces), FxThread, FluentIcon, UiImages}");

            Class<?> strings = com.kor.admiralty.ui.resources.Strings.class;
            Set<String> actualStringsNamespaces = Arrays.stream(strings.getDeclaredClasses())
                    .filter(nested -> !nested.isSynthetic() && Modifier.isPublic(nested.getModifiers()))
                    .map(Class::getSimpleName)
                    .collect(Collectors.toSet());
            assertEquals(expectedStringsNamespaces, actualStringsNamespaces,
                    "Strings nested namespaces must match canonical JavaFX/GLOSSARY names");

            Class<?> fxThread = com.kor.admiralty.ui.resources.FxThread.class;
            java.lang.reflect.Method requireFx = fxThread.getDeclaredMethod("requireApplicationThread", String.class);
            Class<?> fluentIcon = com.kor.admiralty.ui.resources.FluentIcon.class;
            Class<?> uiImages = com.kor.admiralty.ui.resources.UiImages.class;

            List<String> eagerUiImageFields = Arrays.stream(uiImages.getDeclaredFields())
                    .filter(field -> !field.isSynthetic() && Modifier.isStatic(field.getModifiers()))
                    .filter(field -> isEagerImageOrToolkitType(field.getType()))
                    .map(java.lang.reflect.Field::getName)
                    .sorted()
                    .toList();
            List<String> eagerFluentIconFields = Arrays.stream(fluentIcon.getDeclaredFields())
                    .filter(field -> !field.isSynthetic() && Modifier.isStatic(field.getModifiers()))
                    .filter(field -> isEagerImageOrToolkitType(field.getType()))
                    .map(java.lang.reflect.Field::getName)
                    .sorted()
                    .toList();

            Path cssPath = resourcesRoot.resolve("fluent-overrides.css");
            String cssContent = Files.readString(cssPath);
            String stringsTokens = codeTokensOnly(Files.readString(resourcesRoot.resolve("Strings.java")));

            List<String> retiredStringsSymbols = List.of(
                    "MsgVersionInfo", "MsgNoSolution",
                    "HtmlActiveShips", "HtmlMaintenanceShips", "HtmlOneTimeShips",
                    "HtmlPlanAssignments", "HtmlClearAssignments", "HtmlDeployShips", "HtmlSlot",
                    "LabelWindowPosition", "DescLHS", "DescCTR", "DescRHS", "LabelFilter",
                    "ColorPositive", "ColorNegative", "TabAssignedShips", "TabAssignmentStats",
                    "DescShipStats", "TitleRemoveActiveShips", "labelCRIT",
                    "DefaultShipName", "DefaultSpecialAbility",
                    "ErrorReading", "ErrorNoMD5", "ErrorMalformedUrl", "ErrorInitJAXB",
                    "Shared", "ShipStatistics", "AdmiralPanel", "AssignmentPanel",
                    "ShipDetailsPanel", "ShipSelectionPanel", "ExceptionDialog");
            Set<String> admiraltyConsoleFields = Arrays.stream(
                            com.kor.admiralty.ui.resources.Strings.AdmiraltyConsole.class.getDeclaredFields())
                    .filter(field -> !field.isSynthetic())
                    .map(java.lang.reflect.Field::getName)
                    .collect(Collectors.toSet());
            String uiImagesCode = codeTokensOnly(Files.readString(resourcesRoot.resolve("UiImages.java")));

            List<String> retiredChromePngs = List.of(
                    "add.png", "remove.png", "all_left.png", "one_left.png",
                    "all_right.png", "one_right.png", "best.png",
                    "lhs.png", "ctr.png", "rhs.png", "pin.png", "info.png",
                    "chart.png", "export.png", "import.png", "plus.png", "minus.png", "person.png");

            assertAll(
                    () -> assertTrue(Modifier.isPublic(fxThread.getModifiers()) && Modifier.isFinal(fxThread.getModifiers())),
                    () -> assertEquals(List.of(), exposedConstructors(fxThread)),
                    () -> assertTrue(Modifier.isPublic(requireFx.getModifiers()) && Modifier.isStatic(requireFx.getModifiers())),
                    () -> assertTrue(fluentIcon.isEnum()),
                    () -> assertEquals(List.of(), eagerFluentIconFields,
                            "FluentIcon must not hold eager Image/Toolkit static fields"),
                    () -> assertTrue(Modifier.isPublic(uiImages.getModifiers()) && Modifier.isFinal(uiImages.getModifiers())),
                    () -> assertEquals(List.of(), exposedConstructors(uiImages)),
                    () -> assertEquals(List.of(), eagerUiImageFields,
                            "UiImages must not declare eager static Image/Toolkit fields"),
                    () -> assertFalse(uiImagesCode.contains("Toolkit"),
                            "UiImages must not reference Toolkit"),
                    () -> assertFalse(admiraltyConsoleFields.contains("LabelShipStats"),
                            "Retired Strings.AdmiraltyConsole.LabelShipStats must remain absent"),
                    () -> assertFalse(admiraltyConsoleFields.contains("DescShipStats"),
                            "Retired Strings.AdmiraltyConsole.DescShipStats must remain absent"),
                    () -> assertTrue(Files.isRegularFile(cssPath), "fluent-overrides.css must exist"),
                    () -> assertTrue(cssContent.contains("-aso-card-bg: #0E1422;"),
                            "fluent-overrides.css must lock Always-Dark STO Ship card surface"),
                    () -> assertFalse(cssContent.contains(".proto-"),
                            "fluent-overrides.css must omit throwaway prototype styles"),
                    () -> assertFalse(cssContent.contains(".polarity-preview-"),
                            "fluent-overrides.css must omit throwaway polarity preview styles"),
                    () -> assertFalse(stringsTokens.contains("toFunctionString(")),
                    () -> assertFalse(Files.exists(resourcesRoot.resolve("Swing.java"))),
                    () -> assertFalse(Files.exists(resourcesRoot.resolve("Images.java"))),
                    () -> assertThrows(ClassNotFoundException.class,
                            () -> Class.forName("com.kor.admiralty.ui.resources.Swing")),
                    () -> assertThrows(ClassNotFoundException.class,
                            () -> Class.forName("com.kor.admiralty.ui.resources.Images")),
                    () -> assertTrue(Files.isRegularFile(resourcesRoot.resolve("aso.png"))),
                    () -> assertTrue(Files.isRegularFile(resourcesRoot.resolve("eng.png"))),
                    () -> assertTrue(Files.isRegularFile(resourcesRoot.resolve("tac.png"))),
                    () -> assertTrue(Files.isRegularFile(resourcesRoot.resolve("sci.png"))));

            for (String retiredSymbol : retiredStringsSymbols) {
                Pattern symbolPattern = Pattern.compile("\\b" + Pattern.quote(retiredSymbol) + "\\b");
                assertFalse(symbolPattern.matcher(stringsTokens).find(),
                        () -> "Retired Strings symbol returned: " + retiredSymbol);
            }
            for (String retiredPng : retiredChromePngs) {
                assertFalse(Files.exists(resourcesRoot.resolve(retiredPng)),
                        () -> "Retired chrome PNG still present: " + retiredPng);
            }
        }

        /**
         * Locks top-level com.kor.admiralty.ui public seams to AdmiraltyConsole (extends Application)
         * and ShipFilterDiagnostic, locks all package-private final shell/host/view/dialog types,
         * verifies AdmiralWorkspaceHost and ShipUsageView do not leak listener interfaces,
         * and keeps AdmiralsStore out of all UI sources.
         */
        @Test
        void uiTopLevelExposesOnlyAdmiraltyConsoleAndShipFilterDiagnostic()
                throws IOException, ClassNotFoundException {
            Path uiRoot = SOURCE_ROOT.resolve("ui");
            List<Path> topLevelUiSources;
            try (Stream<Path> direct = Files.list(uiRoot)) {
                topLevelUiSources = direct
                        .filter(Files::isRegularFile)
                        .filter(path -> path.toString().endsWith(".java"))
                        .toList();
            }
            Set<String> expectedTopLevelPublic = Set.of("AdmiraltyConsole", "ShipFilterDiagnostic");
            Pattern publicType = Pattern.compile(
                    "\\bpublic\\s+(?:(?:abstract|static|final|sealed|non-sealed)\\s+)*"
                            + "(?:class|@?interface|record|enum)\\s+(\\w+)");
            Set<String> actualTopLevelPublic = new HashSet<>();
            for (Path source : topLevelUiSources) {
                var matcher = publicType.matcher(codeTokensOnly(Files.readString(source)));
                while (matcher.find()) {
                    actualTopLevelPublic.add(matcher.group(1));
                }
            }

            Class<?> console = com.kor.admiralty.ui.AdmiraltyConsole.class;
            Class<?> desktopLaunch = Class.forName("com.kor.admiralty.ui.DesktopLaunch");
            Class<?> consoleShell = Class.forName("com.kor.admiralty.ui.ConsoleShell");
            Class<?> workspaceHost = Class.forName("com.kor.admiralty.ui.AdmiralWorkspaceHost");
            Class<?> shipUsageView = Class.forName("com.kor.admiralty.ui.ShipUsageView");
            Class<?> traitsView = Class.forName("com.kor.admiralty.ui.GameDataStarshipTraitsView");
            Class<?> themeController = Class.forName("com.kor.admiralty.ui.FluentThemeController");
            Class<?> aboutDialog = Class.forName("com.kor.admiralty.ui.AboutDialog");
            Class<?> errorDialog = Class.forName("com.kor.admiralty.ui.ErrorDialog");
            Class<?> confirmationDialogs = Class.forName("com.kor.admiralty.ui.ConfirmationDialogs");
            Set<String> retiredFields = Set.of("CONSOLE", "STATS_FRAME");
            Set<String> retiredMethods = Set.of("bootstrapApplication", "getShipDatabase", "getAdmirals");

            assertAll(
                    () -> assertEquals(expectedTopLevelPublic, actualTopLevelPublic,
                            "Top-level com.kor.admiralty.ui must expose only AdmiraltyConsole and ShipFilterDiagnostic"),
                    () -> assertTrue(Modifier.isPublic(console.getModifiers()) && Modifier.isFinal(console.getModifiers())),
                    () -> assertSame(javafx.application.Application.class, console.getSuperclass(),
                            "AdmiraltyConsole must extend javafx.application.Application"),
                    () -> assertEquals(List.of(), Arrays.stream(console.getDeclaredFields())
                            .map(java.lang.reflect.Field::getName).filter(retiredFields::contains).toList()),
                    () -> assertEquals(List.of(), Arrays.stream(console.getDeclaredMethods())
                            .map(java.lang.reflect.Method::getName).filter(retiredMethods::contains).toList()),
                    () -> assertPackagePrivateFinalType(desktopLaunch),
                    () -> assertEquals(List.of(), Arrays.stream(desktopLaunch.getDeclaredClasses())
                            .map(Class::getSimpleName)
                            .filter("SessionOpener"::equals)
                            .toList(),
                            "Unused DesktopLaunch.SessionOpener must remain absent"),
                    () -> assertPackagePrivateFinalType(consoleShell),
                    () -> assertPackagePrivateFinalType(workspaceHost),
                    () -> assertFalse(java.beans.PropertyChangeListener.class.isAssignableFrom(workspaceHost),
                            "AdmiralWorkspaceHost must use private listener fields rather than implementing PropertyChangeListener"),
                    () -> assertFalse(com.kor.admiralty.beans.RosterChangeListener.class.isAssignableFrom(workspaceHost),
                            "AdmiralWorkspaceHost must not implement RosterChangeListener"),
                    () -> assertPackagePrivateFinalType(shipUsageView),
                    () -> assertFalse(java.beans.PropertyChangeListener.class.isAssignableFrom(shipUsageView),
                            "ShipUsageView must use private listener fields rather than implementing PropertyChangeListener"),
                    () -> assertFalse(com.kor.admiralty.beans.RosterChangeListener.class.isAssignableFrom(shipUsageView),
                            "ShipUsageView must not implement RosterChangeListener"),
                    () -> assertPackagePrivateFinalType(traitsView),
                    () -> assertPackagePrivateFinalType(themeController),
                    () -> assertPackagePrivateFinalType(aboutDialog),
                    () -> assertPackagePrivateFinalType(errorDialog),
                    () -> assertPackagePrivateFinalType(confirmationDialogs),
                    () -> assertNoTypeReference(uiRoot, "AdmiralsStore"));
        }

        /**
         * Locks ThemeMode, WindowBounds, WindowPlacement, UserPreferences, and
         * UserPreferencesStore as package-private final JavaFX-free types in
         * com.kor.admiralty.ui delegating atomic writes directly to AtomicFileReplacement (#115).
         */
        @Test
        void userPreferencesSeamRemainsPackagePrivateFinalFxFreeAndDelegatesToAtomicFileReplacement()
                throws IOException, ClassNotFoundException {
            Path uiRoot = SOURCE_ROOT.resolve("ui");
            Class<?> themeMode = Class.forName("com.kor.admiralty.ui.ThemeMode");
            Class<?> windowBounds = Class.forName("com.kor.admiralty.ui.WindowBounds");
            Class<?> windowPlacement = Class.forName("com.kor.admiralty.ui.WindowPlacement");
            Class<?> userPreferences = Class.forName("com.kor.admiralty.ui.UserPreferences");
            Class<?> store = Class.forName("com.kor.admiralty.ui.UserPreferencesStore");

            List<String> retiredNestedFileMovers = Arrays.stream(store.getDeclaredClasses())
                    .filter(nested -> !nested.isSynthetic())
                    .map(Class::getSimpleName)
                    .filter("FileMover"::equals)
                    .toList();

            Path storeSource = uiRoot.resolve("UserPreferencesStore.java");
            String storeCode = codeTokensOnly(Files.readString(storeSource));

            assertAll(
                    () -> assertTrue(themeMode.isEnum()
                            && Modifier.isFinal(themeMode.getModifiers())
                            && !Modifier.isPublic(themeMode.getModifiers())
                            && !Modifier.isProtected(themeMode.getModifiers())
                            && !Modifier.isPrivate(themeMode.getModifiers()),
                            "ThemeMode must be a package-private final enum"),
                    () -> assertEquals(List.of(), exposedConstructors(themeMode)),
                    () -> assertEquals(List.of(), Arrays.stream(themeMode.getDeclaredFields())
                            .filter(field -> !field.isSynthetic() && !field.isEnumConstant()
                                    && (Modifier.isPublic(field.getModifiers())
                                            || Modifier.isProtected(field.getModifiers())))
                            .map(java.lang.reflect.Field::getName)
                            .toList()),
                    () -> assertPackagePrivateFinalRecord(windowBounds),
                    () -> assertPackagePrivateFinalRecord(windowPlacement),
                    () -> assertPackagePrivateFinalRecord(userPreferences),
                    () -> assertPackagePrivateFinalType(store),
                    () -> assertEquals(List.of(), retiredNestedFileMovers,
                            "UserPreferencesStore must reuse AtomicFileReplacement.FileMover without duplicating it"),
                    () -> assertEquals(List.of(), declaredMethodsNamed(store, "installWithRollback"),
                            "UserPreferencesStore must delegate rollback directly to AtomicFileReplacement"),
                    () -> assertTrue(Pattern.compile("\\bAtomicFileReplacement\\s*\\.\\s*replace\\s*\\(")
                                    .matcher(storeCode).find(),
                            "UserPreferencesStore must delegate persistence to AtomicFileReplacement.replace(...)"));

            List<String> preferencesSources = List.of(
                    "ThemeMode.java",
                    "WindowBounds.java",
                    "WindowPlacement.java",
                    "UserPreferences.java",
                    "UserPreferencesStore.java");
            for (String fileName : preferencesSources) {
                Path source = uiRoot.resolve(fileName);
                String code = codeTokensOnly(Files.readString(source));
                assertAll(
                        () -> assertTrue(Files.isRegularFile(source), () -> "Missing preferences source: " + source),
                        () -> assertNoImport(source, "javafx"),
                        () -> assertNoImport(source, "javax.swing"),
                        () -> assertNoImport(source, "java.awt"),
                        () -> assertNoImport(source, "jakarta.xml.bind"),
                        () -> assertFalse(Pattern.compile("\\bjavafx\\s*\\.").matcher(code).find(),
                                () -> source + " must remain JavaFX-free"));
            }
        }

        /**
         * Bans Platform.exit() outside AdmiraltyConsole/DesktopLaunch and bans
         * System.exit() / Runtime.exit/halt outside headless CLI entry points.
         */
        @Test
        void platformExitAndSystemExitAreConfinedToApprovedEntryPoints() throws IOException {
            Set<Path> platformExitAllowed = Set.of(
                    SOURCE_ROOT.resolve("ui/AdmiraltyConsole.java"),
                    SOURCE_ROOT.resolve("ui/DesktopLaunch.java"));
            Set<Path> systemExitAllowed = Set.of(
                    SOURCE_ROOT.resolve("GameDataValidator.java"),
                    SOURCE_ROOT.resolve("ui/ShipFilterDiagnostic.java"),
                    SOURCE_ROOT.resolve("ui/artwork/ShipArtworkTool.java"));

            Pattern platformExit = Pattern.compile("\\bPlatform\\s*\\.\\s*exit\\s*\\(");
            Pattern systemExit = Pattern.compile("\\bSystem\\s*\\.\\s*exit\\s*\\(");
            Pattern runtimeHalt = Pattern.compile("\\bRuntime\\s*\\.\\s*getRuntime\\s*\\(\\s*\\)\\s*\\.\\s*(?:exit|halt)\\s*\\(");

            for (Path source : javaSourcesUnder(SOURCE_ROOT)) {
                String code = codeTokensOnly(Files.readString(source));
                if (!platformExitAllowed.contains(source)) {
                    assertFalse(platformExit.matcher(code).find(),
                            () -> "Platform.exit() is banned outside AdmiraltyConsole/DesktopLaunch: " + source);
                }
                if (!systemExitAllowed.contains(source)) {
                    assertFalse(systemExit.matcher(code).find(),
                            () -> "System.exit() is banned outside headless CLI entry points: " + source);
                }
                assertFalse(runtimeHalt.matcher(code).find(),
                        () -> "Runtime.getRuntime().exit/halt() is banned in production sources: " + source);
            }
        }
    }

    @Nested
    class RetiredSwingAndLegacyTypes {

        /**
         * Global bans across all production sources: Swing, javafx.swing, FXML, WebView,
         * SwingX, txtmark, javax.xml.bind, java.util.prefs, and Beans.isDesignTime().
         */
        @Test
        void productionSourcesContainNoSwingFxmlWebViewLegacyDepsPrefsOrDesignTimeChecks() throws IOException {
            List<String> forbiddenPackages = List.of(
                    "javax.swing",
                    "javafx.swing",
                    "javafx.fxml",
                    "javafx.scene.web",
                    "org.jdesktop.swingx",
                    "com.github.rjeschke.txtmark",
                    "javax.xml.bind",
                    "java.util.prefs",
                    "java.beans.Beans");

            for (String forbidden : forbiddenPackages) {
                assertNoImport(SOURCE_ROOT, forbidden);
            }

            List<Pattern> forbiddenPatterns = List.of(
                    Pattern.compile("\\bjavax\\s*\\.\\s*swing\\b"),
                    Pattern.compile("\\bjavafx\\s*\\.\\s*swing\\b"),
                    Pattern.compile("\\bjavafx\\s*\\.\\s*fxml\\b"),
                    Pattern.compile("\\bjavafx\\s*\\.\\s*scene\\s*\\.\\s*web\\b"),
                    Pattern.compile("\\borg\\s*\\.\\s*jdesktop\\s*\\.\\s*swingx\\b"),
                    Pattern.compile("\\bcom\\s*\\.\\s*github\\s*\\.\\s*rjeschke\\s*\\.\\s*txtmark\\b"),
                    Pattern.compile("\\bjavax\\s*\\.\\s*xml\\s*\\.\\s*bind\\b"),
                    Pattern.compile("\\bjava\\s*\\.\\s*util\\s*\\.\\s*prefs\\b"),
                    Pattern.compile("\\bjava\\s*\\.\\s*beans\\s*\\.\\s*Beans\\b"),
                    Pattern.compile("\\bBeans\\s*\\.\\s*isDesignTime\\s*\\("),
                    Pattern.compile("\\bisDesignTime\\s*\\("));

            for (Path source : javaSourcesUnder(SOURCE_ROOT)) {
                String code = codeTokensOnly(Files.readString(source));
                for (Pattern pattern : forbiddenPatterns) {
                    assertFalse(pattern.matcher(code).find(),
                            () -> source + " matches banned pattern " + pattern.pattern());
                }
            }
        }

        /**
         * Bans AWT GUI types everywhere (Window, Component, Container, Toolkit, EventQueue,
         * Desktop, Frame, Dialog) and confines java.awt.* / javax.imageio.* strictly to ui.artwork.
         */
        @Test
        void awtGuiTypesAreBannedEverywhereAndAwtImagingIsConfinedToShipArtwork() throws IOException {
            Path artworkRoot = SOURCE_ROOT.resolve("ui/artwork");
            List<String> bannedAwtGuiTypes = List.of(
                    "Window", "Component", "Container", "Toolkit",
                    "EventQueue", "Desktop", "Frame", "Dialog");
            Pattern qualifiedAwt = Pattern.compile("\\bjava\\s*\\.\\s*awt\\b");
            Pattern qualifiedImageIo = Pattern.compile("\\bjavax\\s*\\.\\s*imageio\\b");
            Pattern awtWildcardImport = Pattern.compile("(?m)^\\s*import\\s+java\\.awt\\.\\*\\s*;");

            for (Path source : javaSourcesUnder(SOURCE_ROOT)) {
                String raw = Files.readString(source);
                String code = codeTokensOnly(raw);
                if (!source.startsWith(artworkRoot)) {
                    assertAll(
                            () -> assertNoImport(source, "java.awt"),
                            () -> assertNoImport(source, "javax.imageio"),
                            () -> assertFalse(qualifiedAwt.matcher(code).find(),
                                    () -> source + " must not reference java.awt outside ui.artwork"),
                            () -> assertFalse(qualifiedImageIo.matcher(code).find(),
                                    () -> source + " must not reference javax.imageio outside ui.artwork"));
                } else {
                    assertFalse(awtWildcardImport.matcher(raw).find(),
                            () -> source + " must not use wildcard import java.awt.*");
                    for (String guiType : bannedAwtGuiTypes) {
                        assertNoImport(source, "java.awt." + guiType);
                        Pattern qualifiedGui = Pattern.compile("\\bjava\\s*\\.\\s*awt\\s*\\.\\s*" + guiType + "\\b");
                        assertFalse(qualifiedGui.matcher(code).find(),
                                () -> source + " must not reference java.awt." + guiType);
                    }
                }
            }
        }

        /** Verifies retired packages, retired Swing/legacy types, and Swing Metal view PNGs remain absent. */
        @Test
        void retiredPackagesTypesAndSwingBaselinesRemainAbsent() throws IOException {
            List<String> retiredDirectories = List.of(
                    "ui/panels", "ui/renderers", "ui/util", "ui/components",
                    "ui/models", "ui/workers", "rules", "rewards", "io/ruleparser");
            for (String dir : retiredDirectories) {
                assertFalse(Files.exists(SOURCE_ROOT.resolve(dir)),
                        () -> "Retired package directory must remain deleted: " + dir);
            }
            assertFalse(Files.exists(Path.of("test", "resources", "ship-artwork", "views")),
                    "Retired Swing Metal ship-artwork/views baseline directory must remain deleted");

            List<Path> productionSources = javaSourcesUnder(SOURCE_ROOT);
            List<String> retiredTypes = List.of(
                    // Lifecycle & downloaders
                    "App", "SwingWorkerExecutor", "StandaloneArtworkCloseListener",
                    "FileDownloader", "UpdateDataFiles", "BackgroundJobs",
                    // Store, CSV parsers, reference & Special Ability models
                    "Datastore", "AssignmentsParser", "EventsParser", "RenamedShipParser",
                    "ShipDatabaseParser", "TraitsParser", "ShipImpl", "ShipComparator",
                    "AdmAssignment", "AssignmentView", "DeploymentRejectionReason",
                    "ScoringEffects", "RuleType", "SpecialAbilityParser", "SpecialAbilityParser2",
                    "DataValidator",
                    // Comparators & retired artwork
                    "DeploymentCountShipComparator", "LeastUsedShipComparator", "MostUsedShipComparator",
                    "HasScore", "ScoreComparator",
                    "ShipIconFactory", "GenericShipIconFactory", "ActualShipIconFactory",
                    "ShipArtworkIconFactory", "IconCache", "ShipIconLoader", "ArtworkHandle",
                    // Retired Swing UI & filter/renderer types
                    "Swing", "Images", "AdmiralPanel", "AdmiralPanel2", "AdmiralUI",
                    "AssignmentPanel", "ExceptionDialog", "ShipUsageFrame", "ShipUsagePanel",
                    "TraitViewer", "ShipDetailsPanel", "TraitColumnList", "RosterScrolling",
                    "AutoCompletion", "TextFileFilter", "JColumnList", "JListComponentAdapter",
                    "CustomHTMLEditorKit", "RosterSelectionDialog", "RosterCardSelections",
                    "AdmAssignmentRenderer", "EnumCellRenderer", "CustomFocusTraversalPolicy",
                    "ShipSelectionPanel", "ShipListPanel", "AbstractShipListModel",
                    "ShipListModel", "RosterCardListModel", "ShipUsageListModel",
                    "ShipRowFilter", "ShipTableModel", "IntegerComparator", "DialogSelections");

            for (String retired : retiredTypes) {
                long matchingFiles = productionSources.stream()
                        .filter(path -> path.getFileName().toString().equals(retired + ".java"))
                        .count();
                long declarations = countSourcesDeclaringType(productionSources, retired);
                assertAll(
                        () -> assertEquals(0L, matchingFiles,
                                () -> "Retired file must not return anywhere: " + retired + ".java"),
                        () -> assertEquals(0L, declarations,
                                () -> "Retired type must not return: " + retired));
            }
        }
    }

    // -------------------------------------------------------------------------
    // Shared Static Source & Reflection Helpers
    // -------------------------------------------------------------------------

    private static boolean isEagerImageOrToolkitType(Class<?> type) {
        String name = type.getName();
        return "javafx.scene.image.Image".equals(name)
                || "java.awt.Image".equals(name)
                || "java.awt.image.BufferedImage".equals(name)
                || "java.awt.Toolkit".equals(name)
                || "javax.swing.ImageIcon".equals(name);
    }

    private static List<Path> javaSourcesUnder(Path sourcePath) throws IOException {
        try (Stream<Path> files = Files.walk(sourcePath)) {
            return files
                    .filter(path -> path.toString().endsWith(".java"))
                    .collect(Collectors.toList());
        }
    }

    private static Set<String> publicTypesUnder(Path moduleRoot, Set<String> supported,
                                                String moduleName) throws IOException {
        Pattern publicType = Pattern.compile(
                "\\bpublic\\s+(?:(?:abstract|static|final|sealed|non-sealed)\\s+)*"
                        + "(?:class|@?interface|record|enum)\\s+(\\w+)");
        Set<String> exposedTypes = new HashSet<>();
        for (Path source : javaSourcesUnder(moduleRoot)) {
            var declarations = publicType.matcher(codeTokensOnly(Files.readString(source)));
            while (declarations.find()) {
                String type = declarations.group(1);
                assertTrue(supported.contains(type),
                        () -> "Unexpected public " + moduleName + " seam: " + source + " / " + type);
                exposedTypes.add(type);
            }
        }
        return Set.copyOf(exposedTypes);
    }

    private static void assertNoImport(Path sourcePath, String forbiddenPackage) throws IOException {
        Pattern forbiddenImport = Pattern.compile(
                "(?m)^\\s*import\\s+(?:static\\s+)?"
                        + Pattern.quote(forbiddenPackage)
                        + "(?:\\.|;)");
        for (Path file : javaSourcesUnder(sourcePath)) {
            String source = Files.readString(file);
            assertFalse(
                    forbiddenImport.matcher(source).find(),
                    () -> file + " imports " + forbiddenPackage);
        }
    }

    private static void assertNoUiImports(Path directory, List<String> fileNames) {
        assertFalse(fileNames.isEmpty(), "Expected at least one source file to inspect");
        for (String fileName : fileNames) {
            Path source = directory.resolve(fileName);
            assertAll(
                    () -> assertNoImport(source, "com.kor.admiralty.ui"),
                    () -> assertNoImport(source, "javax.swing"),
                    () -> assertNoImport(source, "java.awt"),
                    () -> assertNoImport(source, "javafx"));
        }
    }

    private static List<String> exposedConstructors(Class<?> type) {
        return Arrays.stream(type.getDeclaredConstructors())
                .filter(constructor -> !constructor.isSynthetic())
                .filter(constructor -> Modifier.isPublic(constructor.getModifiers())
                        || Modifier.isProtected(constructor.getModifiers()))
                .map(java.lang.reflect.Constructor::toGenericString)
                .sorted()
                .toList();
    }

    private static List<String> declaredPublicMethods(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                .map(java.lang.reflect.Method::getName)
                .sorted()
                .toList();
    }

    private static List<String> declaredProtectedMethods(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isProtected(method.getModifiers()))
                .map(java.lang.reflect.Method::getName)
                .sorted()
                .toList();
    }

    private static List<String> exposedFields(Class<?> type) {
        return Arrays.stream(type.getDeclaredFields())
                .filter(field -> !field.isSynthetic()
                        && (Modifier.isPublic(field.getModifiers())
                                || Modifier.isProtected(field.getModifiers())))
                .map(java.lang.reflect.Field::getName)
                .sorted()
                .toList();
    }

    private static List<String> exposedNestedTypes(Class<?> type) {
        return Arrays.stream(type.getDeclaredClasses())
                .filter(nested -> !nested.isSynthetic()
                        && (Modifier.isPublic(nested.getModifiers())
                                || Modifier.isProtected(nested.getModifiers())))
                .map(Class::getSimpleName)
                .sorted()
                .toList();
    }

    private static List<String> declaredMethodsNamed(Class<?> type, String methodName) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(method -> !method.isSynthetic())
                .map(java.lang.reflect.Method::getName)
                .filter(methodName::equals)
                .toList();
    }

    private static void assertNoTypeReference(Path sourcePath, String forbiddenTypeName) throws IOException {
        Pattern reference = Pattern.compile("\\b" + Pattern.quote(forbiddenTypeName) + "\\b");
        for (Path file : javaSourcesUnder(sourcePath)) {
            String code = codeTokensOnly(Files.readString(file));
            assertFalse(
                    reference.matcher(code).find(),
                    () -> file + " references " + forbiddenTypeName);
        }
    }

    private static void assertPackagePrivateNestedType(Map<String, Class<?>> nestedTypes, String typeName) {
        Class<?> nestedType = nestedTypes.get(typeName);
        assertNotNull(nestedType, () -> "Expected nested seam " + typeName);
        int modifiers = nestedType.getModifiers();
        assertAll(
                () -> assertFalse(Modifier.isPublic(modifiers), () -> typeName + " must not be public"),
                () -> assertFalse(Modifier.isProtected(modifiers), () -> typeName + " must not be protected"),
                () -> assertFalse(Modifier.isPrivate(modifiers), () -> typeName + " must not be private"));
    }

    private static void assertPackagePrivateFinalType(Class<?> type) {
        assertPackagePrivateFinalType(type, Set.of());
    }

    private static void assertPackagePrivateFinalRecord(Class<?> type) {
        String typeName = type.getSimpleName();
        int modifiers = type.getModifiers();
        assertAll(
                () -> assertTrue(type.isRecord(), () -> typeName + " must remain a record"),
                () -> assertTrue(Modifier.isFinal(modifiers), () -> typeName + " must remain final"),
                () -> assertFalse(Modifier.isPublic(modifiers), () -> typeName + " must remain package-private"),
                () -> assertFalse(Modifier.isProtected(modifiers), () -> typeName + " must remain package-private"),
                () -> assertFalse(Modifier.isPrivate(modifiers), () -> typeName + " must remain package-private"),
                () -> assertEquals(List.of(), exposedConstructors(type),
                        () -> typeName + " must not expose public or protected constructors"),
                () -> assertEquals(List.of(), declaredProtectedMethods(type)),
                () -> assertEquals(List.of(), exposedFields(type)),
                () -> assertEquals(List.of(), exposedNestedTypes(type)));
    }

    private static void assertPackagePrivateFinalType(Class<?> type, Set<String> allowedPublicMethods) {
        String typeName = type.getSimpleName();
        int modifiers = type.getModifiers();
        List<String> expectedPublicMethods = allowedPublicMethods.stream().sorted().toList();
        assertAll(
                () -> assertFalse(type.isInterface(), () -> typeName + " must remain a concrete class"),
                () -> assertTrue(Modifier.isFinal(modifiers), () -> typeName + " must remain final"),
                () -> assertFalse(Modifier.isPublic(modifiers), () -> typeName + " must remain package-private"),
                () -> assertFalse(Modifier.isProtected(modifiers), () -> typeName + " must remain package-private"),
                () -> assertFalse(Modifier.isPrivate(modifiers), () -> typeName + " must remain package-private"),
                () -> assertEquals(List.of(), exposedConstructors(type),
                        () -> typeName + " must not expose public or protected constructors"),
                () -> assertEquals(expectedPublicMethods, declaredPublicMethods(type)),
                () -> assertEquals(List.of(), declaredProtectedMethods(type)),
                () -> assertEquals(List.of(), exposedFields(type)),
                () -> assertEquals(List.of(), exposedNestedTypes(type)));
    }

    private static void assertOnlyFileImports(
            Path sourceRoot,
            String confinedPackage,
            Path allowedFile) throws IOException {
        for (Path file : javaSourcesUnder(sourceRoot)) {
            if (!file.equals(allowedFile)) {
                assertNoImport(file, confinedPackage);
            }
        }
    }

    private static long countSourcesDeclaringType(List<Path> sources, String typeName) throws IOException {
        Pattern declaration = Pattern.compile(
                "\\b(?:(?:public|protected|private|abstract|static|final|sealed|non-sealed)\\s+)*"
                        + "(?:class|interface|record|enum)\\s+"
                        + Pattern.quote(typeName)
                        + "\\b");
        long declarations = 0;
        for (Path source : sources) {
            if (declaration.matcher(codeTokensOnly(Files.readString(source))).find()) {
                declarations++;
            }
        }
        return declarations;
    }

    private static String codeTokensOnly(String source) {
        StringBuilder code = new StringBuilder(source.length());
        JavaSourceRegion region = JavaSourceRegion.CODE;
        for (int index = 0; index < source.length(); index++) {
            char current = source.charAt(index);
            char next = index + 1 < source.length() ? source.charAt(index + 1) : '\0';
            if (region == JavaSourceRegion.LINE_COMMENT) {
                code.append(current == '\n' ? '\n' : ' ');
                if (current == '\n') {
                    region = JavaSourceRegion.CODE;
                }
            } else if (region == JavaSourceRegion.BLOCK_COMMENT) {
                code.append(current == '\n' ? '\n' : ' ');
                if (current == '*' && next == '/') {
                    code.append(' ');
                    index++;
                    region = JavaSourceRegion.CODE;
                }
            } else if (region == JavaSourceRegion.STRING || region == JavaSourceRegion.CHARACTER) {
                code.append(current == '\n' ? '\n' : ' ');
                if (current == '\\' && next != '\0') {
                    code.append(next == '\n' ? '\n' : ' ');
                    index++;
                } else if ((region == JavaSourceRegion.STRING && current == '"')
                        || (region == JavaSourceRegion.CHARACTER && current == '\'')) {
                    region = JavaSourceRegion.CODE;
                }
            } else if (region == JavaSourceRegion.TEXT_BLOCK) {
                code.append(current == '\n' ? '\n' : ' ');
                if (current == '"' && source.startsWith("\"\"\"", index)) {
                    code.append("  ");
                    index += 2;
                    region = JavaSourceRegion.CODE;
                }
            } else if (current == '/' && next == '/') {
                code.append("  ");
                index++;
                region = JavaSourceRegion.LINE_COMMENT;
            } else if (current == '/' && next == '*') {
                code.append("  ");
                index++;
                region = JavaSourceRegion.BLOCK_COMMENT;
            } else if (current == '"' && source.startsWith("\"\"\"", index)) {
                code.append("   ");
                index += 2;
                region = JavaSourceRegion.TEXT_BLOCK;
            } else if (current == '"') {
                code.append(' ');
                region = JavaSourceRegion.STRING;
            } else if (current == '\'') {
                code.append(' ');
                region = JavaSourceRegion.CHARACTER;
            } else {
                code.append(current);
            }
        }
        return code.toString();
    }

    private static Set<Path> reachableProjectSources(Path sourceRoot, Path rootSource) throws IOException {
        return reachableProjectSources(sourceRoot, rootSource, Set.of());
    }

    private static Set<Path> reachableProjectSources(
            Path sourceRoot, Path rootSource, Set<Path> terminalPackages) throws IOException {
        Map<String, Path> sourcesByType = new HashMap<>();
        Map<Path, String> typesBySource = new HashMap<>();
        Map<String, List<Path>> sourcesByPackage = new HashMap<>();
        for (Path source : javaSourcesUnder(sourceRoot)) {
            String typeName = sourceRoot.relativize(source)
                    .toString()
                    .replace(source.getFileSystem().getSeparator(), ".")
                    .replaceFirst("\\.java$", "");
            sourcesByType.put(typeName, source);
            typesBySource.put(source, typeName);
            String packageName = typeName.substring(0, typeName.lastIndexOf('.'));
            sourcesByPackage.computeIfAbsent(packageName, ignored -> new ArrayList<>())
                    .add(source);
        }

        Pattern importedType = Pattern.compile("(?m)^\\s*import\\s+(?:static\\s+)?([\\w.]+(?:\\*)?)\\s*;");
        Set<Path> reachable = new HashSet<>();
        Deque<Path> pending = new ArrayDeque<>();
        reachable.add(rootSource);
        pending.add(rootSource);
        while (!pending.isEmpty()) {
            Path source = pending.removeFirst();
            if (terminalPackages.stream().anyMatch(source::startsWith)) {
                continue;
            }
            String contents = Files.readString(source);
            String codeContents = codeTokensOnly(contents);
            var imports = importedType.matcher(codeContents);
            while (imports.find()) {
                String importedName = imports.group(1);
                if (importedName.endsWith(".*")) {
                    importedName = importedName.substring(0, importedName.length() - 2);
                    for (Path importedSource : sourcesByPackage.getOrDefault(importedName, List.of())) {
                        String simpleName = importedSource.getFileName().toString().replaceFirst("\\.java$", "");
                        if (Pattern.compile("\\b" + Pattern.quote(simpleName) + "\\b").matcher(codeContents).find()
                                && reachable.add(importedSource)) {
                            pending.add(importedSource);
                        }
                    }
                }
                while (importedName.contains(".")) {
                    Path importedSource = sourcesByType.get(importedName);
                    if (importedSource != null) {
                        if (reachable.add(importedSource)) {
                            pending.add(importedSource);
                        }
                        break;
                    }
                    importedName = importedName.substring(0, importedName.lastIndexOf('.'));
                }
            }

            for (Map.Entry<String, Path> candidate : sourcesByType.entrySet()) {
                if (Pattern.compile("\\b" + Pattern.quote(candidate.getKey()) + "\\b")
                        .matcher(codeContents).find() && reachable.add(candidate.getValue())) {
                    pending.add(candidate.getValue());
                }
            }

            String sourceType = typesBySource.get(source);
            String packageName = sourceType.substring(0, sourceType.lastIndexOf('.'));
            for (Path candidate : sourcesByPackage.getOrDefault(packageName, List.of())) {
                if (candidate.equals(source)) {
                    continue;
                }
                String simpleName = candidate.getFileName().toString().replaceFirst("\\.java$", "");
                if (Pattern.compile("\\b" + Pattern.quote(simpleName) + "\\b").matcher(codeContents).find()
                        && reachable.add(candidate)) {
                    pending.add(candidate);
                }
            }
        }
        return Set.copyOf(reachable);
    }

    private enum JavaSourceRegion {
        CODE,
        LINE_COMMENT,
        BLOCK_COMMENT,
        STRING,
        CHARACTER,
        TEXT_BLOCK
    }
}
