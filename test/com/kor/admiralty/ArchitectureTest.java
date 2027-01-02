/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty;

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
 * Guards the architectural seams established by the GameData migration, the
 * sole Admiral workspace cutover, and the application lifecycle cutover.
 */
class ArchitectureTest {

    /**
     * Keeps Assignment a final immutable domain record without UI, Swing, or AWT
     * imports and rejects any return of the retired AssignmentView type.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void assignmentRemainsAnImmutableDomainRecordAndAssignmentViewIsAbsent() throws IOException {
        Class<?> assignment = com.kor.admiralty.beans.Assignment.class;
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path assignmentSource = sourceRoot.resolve("beans/Assignment.java");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);

        assertAll(
                () -> assertTrue(assignment.isRecord(),
                        "Assignment must remain an immutable record"),
                () -> assertTrue(Modifier.isFinal(assignment.getModifiers()),
                        "Assignment must remain final"),
                () -> assertNoImport(assignmentSource, "com.kor.admiralty.ui"),
                () -> assertNoImport(assignmentSource, "javax.swing"),
                () -> assertNoImport(assignmentSource, "java.awt"),
                () -> assertFalse(Files.exists(sourceRoot.resolve("beans/AssignmentView.java")),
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
                .map(method -> method.toGenericString())
                .toList();
        List<String> listenerFields = Arrays.stream(admiral.getDeclaredFields())
                .filter(field -> java.beans.PropertyChangeListener.class.isAssignableFrom(field.getType()))
                .map(field -> field.getName())
                .toList();

        assertAll(
                () -> assertEquals(List.of(), bulkAssignmentSetters,
                        "Admiral must not declare retired setAssignments"),
                () -> assertEquals(List.of(), listenerFields,
                        "Admiral must not hold a PropertyChangeListener bridge for Assignments"));
    }

    /**
     * Locks {@code Admiral.PROP_USAGE} as a {@code public static final String}
     * constant over {@code Admiral}'s existing {@code PropertyChangeListener}
     * seam, keeps {@code Admiral} and {@code RosterChange} free of UI/Swing/AWT
     * imports, rejects any separate usage-listener interface or registration
     * methods, and keeps {@code RosterChange} unchanged without an
     * {@code Admiral} accessor.
     *
     * @throws IOException            if production sources cannot be scanned
     * @throws ReflectiveOperationException if {@code Admiral.PROP_USAGE} cannot be inspected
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
                .map(method -> method.getName())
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
                .map(method -> method.getName())
                .filter(name -> name.toLowerCase(Locale.ROOT).contains("usage"))
                .collect(Collectors.toSet());

        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path beansRoot = sourceRoot.resolve("beans");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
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
        List<String> rosterChangePublicMethods = declaredPublicMethods(rosterChange);
        List<String> rosterChangeProtectedMethods = declaredProtectedMethods(rosterChange);
        List<String> rosterChangeExposedFields = exposedFields(rosterChange);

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
                () -> assertEquals(List.of("getAfter", "getBefore"), rosterChangePublicMethods,
                        "RosterChange must remain unchanged without an Admiral accessor"),
                () -> assertEquals(List.of(), rosterChangeProtectedMethods,
                        "RosterChange must not expose protected methods"),
                () -> assertEquals(List.of(), rosterChangeExposedFields,
                        "RosterChange must not expose public or protected fields"));

        assertNoUiImports(beansRoot, List.of("Admiral.java", "RosterChange.java"));
    }

    /**
     * Keeps the editor final, non-listening, and limited to complete Assignment
     * and Solution projection plus binding-state inspection.
     */
    @Test
    void assignmentEditorExposesOnlyItsSupportedDeclaredInterface() {
        Class<?> editor = com.kor.admiralty.ui.AssignmentPanel.class;
        List<String> supportedMethods = List.of(
                "hasAssignment",
                "setAssignment",
                "setAssignmentSolution");
        Set<String> retiredMethods = Set.of(
                "hasAssignmentView",
                "setAssignmentView",
                "setShip1",
                "setShip2",
                "setShip3",
                "clearAssignment",
                "clearSolutions",
                "clearShips");
        List<String> declaredPublicMethods = Arrays.stream(editor.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(method -> method.getName())
                .sorted()
                .toList();
        List<String> exposedState = Arrays.stream(editor.getDeclaredFields())
                .filter(field -> Modifier.isPublic(field.getModifiers())
                        || Modifier.isProtected(field.getModifiers()))
                .map(field -> field.getName())
                .sorted()
                .toList();
        List<String> extensionHooks = Arrays.stream(editor.getDeclaredMethods())
                .filter(method -> Modifier.isProtected(method.getModifiers()))
                .map(method -> method.getName())
                .sorted()
                .toList();

        assertAll(
                () -> assertTrue(Modifier.isFinal(editor.getModifiers()),
                        "The Assignment editor must not expose subclass hooks"),
                () -> assertFalse(java.beans.PropertyChangeListener.class.isAssignableFrom(editor),
                        "The editor must not be a model property-change listener"),
                () -> assertEquals(1, Arrays.stream(editor.getDeclaredConstructors())
                        .filter(constructor -> Modifier.isPublic(constructor.getModifiers()))
                        .count(), "The Assignment editor must expose one construction path"),
                () -> assertEquals(supportedMethods, declaredPublicMethods,
                        "Unexpected declared public Assignment editor operation"),
                () -> assertTrue(Collections.disjoint(retiredMethods, declaredPublicMethods),
                        "A retired Assignment editor operation returned"),
                () -> assertEquals(List.of(), exposedState,
                        "Assignment editor presentation state must remain internal"),
                () -> assertEquals(List.of(), extensionHooks,
                        "Assignment editor initialization must not be subclass-extensible"));
    }

    /**
     * Enforces permanent retirement of {@code com.kor.admiralty.ui.util}
     * ({@code AutoCompletion} and {@code TextFileFilter}) across all production
     * sources and locks {@code ComboBoxAutoCompletion} as a package-private
     * {@code final} helper in {@code com.kor.admiralty.ui}.
     *
     * @throws IOException            if production sources cannot be scanned
     * @throws ClassNotFoundException if {@code ComboBoxAutoCompletion} is missing
     */
    @Test
    void comboBoxAutoCompletionIsInternalizedAndUiUtilPackageIsRetired()
            throws IOException, ClassNotFoundException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        long retiredAutoCompletionFiles = productionSources.stream()
                .filter(path -> path.getFileName().toString().equals("AutoCompletion.java"))
                .count();
        long retiredAutoCompletionDeclarations = countSourcesDeclaringType(
                productionSources, "AutoCompletion");
        long retiredTextFileFilterFiles = productionSources.stream()
                .filter(path -> path.getFileName().toString().equals("TextFileFilter.java"))
                .count();
        long retiredTextFileFilterDeclarations = countSourcesDeclaringType(
                productionSources, "TextFileFilter");

        Class<?> autoCompletion = Class.forName("com.kor.admiralty.ui.ComboBoxAutoCompletion");
        int modifiers = autoCompletion.getModifiers();
        List<String> declaredPublicMethods = Arrays.stream(autoCompletion.getDeclaredMethods())
                .filter(method -> !method.isSynthetic())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(method -> method.getName())
                .sorted()
                .toList();
        List<String> declaredProtectedMethods = Arrays.stream(autoCompletion.getDeclaredMethods())
                .filter(method -> !method.isSynthetic())
                .filter(method -> Modifier.isProtected(method.getModifiers()))
                .map(method -> method.getName())
                .sorted()
                .toList();
        List<String> exposedFields = Arrays.stream(autoCompletion.getDeclaredFields())
                .filter(field -> !field.isSynthetic())
                .filter(field -> Modifier.isPublic(field.getModifiers())
                        || Modifier.isProtected(field.getModifiers()))
                .map(field -> field.getName())
                .sorted()
                .toList();
        List<String> exposedNestedTypes = Arrays.stream(autoCompletion.getDeclaredClasses())
                .filter(nested -> !nested.isSynthetic())
                .filter(nested -> Modifier.isPublic(nested.getModifiers())
                        || Modifier.isProtected(nested.getModifiers()))
                .map(Class::getSimpleName)
                .sorted()
                .toList();
        List<java.lang.reflect.Method> enableMethods = Arrays.stream(autoCompletion.getDeclaredMethods())
                .filter(method -> !method.isSynthetic())
                .filter(method -> "enable".equals(method.getName()))
                .toList();
        String autoCompletionSource = codeTokensOnly(
                Files.readString(sourceRoot.resolve("ui/ComboBoxAutoCompletion.java")));

        assertAll(
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/util/AutoCompletion.java")),
                        "Retired ui.util.AutoCompletion source must remain deleted"),
                () -> assertEquals(0L, retiredAutoCompletionFiles,
                        "Retired AutoCompletion.java file must not return anywhere"),
                () -> assertEquals(0L, retiredAutoCompletionDeclarations,
                        "Retired AutoCompletion type must not return"),
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/util/TextFileFilter.java")),
                        "Retired ui.util.TextFileFilter source must remain deleted"),
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/util")),
                        "Retired ui.util package directory must remain deleted"),
                () -> assertEquals(0L, retiredTextFileFilterFiles,
                        "Retired TextFileFilter.java file must not return anywhere"),
                () -> assertEquals(0L, retiredTextFileFilterDeclarations,
                        "Retired TextFileFilter type must not return"),
                () -> assertNoImport(sourceRoot, "com.kor.admiralty.ui.util"),
                () -> assertNoTypeReference(sourceRoot, "TextFileFilter"),
                () -> assertFalse(Modifier.isPublic(modifiers),
                        "ComboBoxAutoCompletion must not be public"),
                () -> assertFalse(Modifier.isProtected(modifiers),
                        "ComboBoxAutoCompletion must not be protected"),
                () -> assertFalse(Modifier.isPrivate(modifiers),
                        "ComboBoxAutoCompletion must not be private"),
                () -> assertTrue(Modifier.isFinal(modifiers),
                        "ComboBoxAutoCompletion must be final"),
                () -> assertEquals(javax.swing.text.PlainDocument.class, autoCompletion.getSuperclass(),
                        "ComboBoxAutoCompletion must remain a PlainDocument"),
                () -> assertEquals(List.of(), exposedConstructors(autoCompletion),
                        "ComboBoxAutoCompletion must not expose public or protected constructors"),
                () -> assertEquals(List.of(), exposedFields,
                        "ComboBoxAutoCompletion must not expose public or protected fields"),
                () -> assertEquals(List.of(), exposedNestedTypes,
                        "ComboBoxAutoCompletion must not expose public or protected nested types"),
                () -> assertEquals(List.of(), declaredProtectedMethods,
                        "ComboBoxAutoCompletion must not declare protected methods"),
                () -> assertEquals(List.of("insertString", "remove"), declaredPublicMethods,
                        "ComboBoxAutoCompletion may only declare PlainDocument public overrides"),
                () -> assertEquals(List.of(), declaredMethodsNamed(autoCompletion, "main"),
                        "ComboBoxAutoCompletion must not include tutorial main()"),
                () -> assertEquals(List.of(), declaredMethodsNamed(autoCompletion, "createAndShowGUI"),
                        "ComboBoxAutoCompletion must not include tutorial createAndShowGUI()"),
                () -> assertEquals(1, enableMethods.size(),
                        "ComboBoxAutoCompletion must declare exactly one enable(...) entry point"),
                () -> assertTrue(enableMethods.stream().allMatch(method -> {
                            int m = method.getModifiers();
                            return Modifier.isStatic(m)
                                    && !Modifier.isPublic(m)
                                    && !Modifier.isProtected(m)
                                    && !Modifier.isPrivate(m);
                        }),
                        "ComboBoxAutoCompletion.enable(...) must be static and package-private"),
                () -> assertFalse(autoCompletionSource.contains("hidePopupOnFocusLoss"),
                        "ComboBoxAutoCompletion must omit the retired Java 1.5 popup workaround"));
    }

    /**
     * Enforces permanent retirement of {@code com.kor.admiralty.ui.components}
     * and unused {@code Strings.ExceptionDialog} constants, and locks
     * {@code com.kor.admiralty.ui.ExceptionDialog} alongside its headless-testable
     * nested {@code Content} panel as package-private {@code final} types.
     *
     * @throws IOException            if production sources cannot be scanned
     * @throws ClassNotFoundException if {@code ExceptionDialog} or {@code Content} is missing
     */
    @Test
    void exceptionDialogIsInternalizedAndUiComponentsPackageIsRetired()
            throws IOException, ClassNotFoundException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path uiRoot = sourceRoot.resolve("ui");
        Path stringsFile = sourceRoot.resolve("ui/resources/Strings.java");
        Path exceptionDialogFile = uiRoot.resolve("ExceptionDialog.java");
        Path desktopLaunchFile = uiRoot.resolve("DesktopLaunch.java");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        List<Path> nonStringsSources = productionSources.stream()
                .filter(path -> !path.equals(stringsFile))
                .toList();
        List<Path> nonOwnerSources = nonStringsSources.stream()
                .filter(path -> !path.equals(exceptionDialogFile) && !path.equals(desktopLaunchFile))
                .toList();
        List<Path> exceptionDialogFiles = productionSources.stream()
                .filter(path -> path.getFileName().toString().equals("ExceptionDialog.java"))
                .toList();
        String stringsTokens = codeTokensOnly(Files.readString(stringsFile));

        Class<?> exceptionDialog = Class.forName("com.kor.admiralty.ui.ExceptionDialog");
        Class<?> content = Class.forName("com.kor.admiralty.ui.ExceptionDialog$Content");
        List<java.lang.reflect.Constructor<?>> dialogConstructors = Arrays.stream(exceptionDialog.getDeclaredConstructors())
                .filter(constructor -> !constructor.isSynthetic())
                .toList();
        List<String> dialogNestedTypes = Arrays.stream(exceptionDialog.getDeclaredClasses())
                .filter(nested -> !nested.isSynthetic())
                .map(Class::getSimpleName)
                .sorted()
                .toList();
        Set<String> stringsExceptionDialogConstants = Arrays.stream(
                        com.kor.admiralty.ui.resources.Strings.ExceptionDialog.class.getDeclaredFields())
                .filter(field -> !field.isSynthetic())
                .filter(field -> Modifier.isPublic(field.getModifiers())
                        && Modifier.isStatic(field.getModifiers())
                        && Modifier.isFinal(field.getModifiers()))
                .map(field -> field.getName())
                .collect(Collectors.toSet());

        assertAll(
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/components/ExceptionDialog.java")),
                        "Retired ui.components.ExceptionDialog source must remain deleted"),
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/components")),
                        "Retired ui.components package directory must remain deleted"),
                () -> assertNoImport(sourceRoot, "com.kor.admiralty.ui.components"),
                () -> assertThrows(ClassNotFoundException.class,
                        () -> Class.forName("com.kor.admiralty.ui.components.ExceptionDialog")),
                () -> assertEquals(List.of(exceptionDialogFile), exceptionDialogFiles,
                        "ExceptionDialog must exist only inside com.kor.admiralty.ui"),
                () -> assertEquals(1L, countSourcesDeclaringType(nonStringsSources, "ExceptionDialog"),
                        "Exactly one production ExceptionDialog class may be declared"),
                () -> {
                    for (Path file : nonOwnerSources) {
                        assertNoTypeReference(file, "ExceptionDialog");
                    }
                },
                () -> assertPackagePrivateFinalType(exceptionDialog),
                () -> assertEquals(javax.swing.JDialog.class, exceptionDialog.getSuperclass(),
                        "ExceptionDialog must remain a JDialog"),
                () -> assertEquals(1, dialogConstructors.size(),
                        "ExceptionDialog must declare only its four-argument constructor"),
                () -> assertArrayEquals(
                        new Class<?>[]{java.awt.Window.class, String.class, String.class, Throwable.class},
                        dialogConstructors.getFirst().getParameterTypes(),
                        "ExceptionDialog constructor signature must match (Window, String, String, Throwable)"),
                () -> assertEquals(List.of(), declaredMethodsNamed(exceptionDialog, "setupUI"),
                        "Retired overridable setupUI() must not return on ExceptionDialog"),
                () -> assertEquals(List.of("Content"), dialogNestedTypes,
                        "ExceptionDialog must declare only Content as its nested seam"),
                () -> assertTrue(Modifier.isStatic(content.getModifiers()),
                        "ExceptionDialog.Content must remain static"),
                () -> assertPackagePrivateFinalType(content),
                () -> assertEquals(javax.swing.JPanel.class, content.getSuperclass(),
                        "ExceptionDialog.Content must remain a JPanel"),
                () -> assertEquals(
                        Set.of("TitleError", "LabelOkay", "LabelViewError", "LabelHideError", "ErrorWriting"),
                        stringsExceptionDialogConstants,
                        "Strings.ExceptionDialog must retain only active dialog and write-error constants"),
                () -> assertFalse(stringsTokens.contains("ErrorReading"),
                        "Retired Strings.ExceptionDialog.ErrorReading must remain deleted"),
                () -> assertFalse(stringsTokens.contains("ErrorNoMD5"),
                        "Retired Strings.ExceptionDialog.ErrorNoMD5 must remain deleted"),
                () -> assertFalse(stringsTokens.contains("ErrorMalformedUrl"),
                        "Retired Strings.ExceptionDialog.ErrorMalformedUrl must remain deleted"),
                () -> assertFalse(stringsTokens.contains("ErrorInitJAXB"),
                        "Retired Strings.ExceptionDialog.ErrorInitJAXB must remain deleted"));
    }

    /**
     * Rejects {@code java.beans.Beans}, {@code Beans.isDesignTime()}, and
     * {@code isDesignTime()} across all production Java sources under
     * {@code com.kor.admiralty}.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void productionSourcesContainNoDesignTimeChecks() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        assertNoImport(sourceRoot, "java.beans.Beans");

        Pattern beansQualifiedPattern = Pattern.compile("\\bjava\\s*\\.\\s*beans\\s*\\.\\s*Beans\\b");
        Pattern beansDesignTimePattern = Pattern.compile("\\bBeans\\s*\\.\\s*isDesignTime\\s*\\(");
        Pattern isDesignTimePattern = Pattern.compile("\\bisDesignTime\\s*\\(");

        for (Path source : javaSourcesUnder(sourceRoot)) {
            String code = codeTokensOnly(Files.readString(source));
            assertAll(
                    () -> assertFalse(beansQualifiedPattern.matcher(code).find(),
                            () -> source + " must not reference java.beans.Beans"),
                    () -> assertFalse(beansDesignTimePattern.matcher(code).find(),
                            () -> source + " must not call Beans.isDesignTime()"),
                    () -> assertFalse(isDesignTimePattern.matcher(code).find(),
                            () -> source + " must not call isDesignTime()"));
        }
    }

    /**
     * Lists Java sources at or beneath one file-system path while closing the
     * traversal stream before returning.
     *
     * @param sourcePath Java source file or directory
     * @return stable list of discovered Java source paths
     * @throws IOException if the source path cannot be walked
     */
    private static List<Path> javaSourcesUnder(Path sourcePath) throws IOException {
        try (Stream<Path> files = Files.walk(sourcePath)) {
            return files
                    .filter(path -> path.toString().endsWith(".java"))
                    .collect(Collectors.toList());
        }
    }

    /**
     * Finds a module's public Java types and rejects names outside its declared seams.
     * Package-private implementation types may change without affecting this check.
     *
     * @param moduleRoot production package to scan
     * @param supported public type names permitted in that package
     * @param moduleName module label used in failure diagnostics
     * @return public type names found in source
     * @throws IOException if module sources cannot be read
     */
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

    /**
     * Scans one Java source file or every Java source beneath a directory for
     * forbidden imports.
     *
     * @param sourcePath       source file or directory to scan
     * @param forbiddenPackage package prefix that must not be imported
     * @throws IOException if a source file cannot be read
     */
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

    /**
     * Verifies each named Java source file under one directory declares no UI,
     * Swing, or AWT imports.
     *
     * @param directory directory containing the source files
     * @param fileNames Java source filenames to scan
     */
    private static void assertNoUiImports(Path directory, List<String> fileNames) {
        assertFalse(fileNames.isEmpty(), "Expected at least one source file to inspect");
        for (String fileName : fileNames) {
            Path source = directory.resolve(fileName);
            assertAll(
                    () -> assertNoImport(source, "com.kor.admiralty.ui"),
                    () -> assertNoImport(source, "javax.swing"),
                    () -> assertNoImport(source, "java.awt"));
        }
    }

    /**
     * Lists non-synthetic public or protected constructor signatures declared
     * on one type.
     *
     * @param type class to inspect
     * @return sorted generic signatures of exposed constructors
     */
    private static List<String> exposedConstructors(Class<?> type) {
        return Arrays.stream(type.getDeclaredConstructors())
                .filter(constructor -> !constructor.isSynthetic())
                .filter(constructor -> Modifier.isPublic(constructor.getModifiers())
                        || Modifier.isProtected(constructor.getModifiers()))
                .map(constructor -> constructor.toGenericString())
                .sorted()
                .toList();
    }

    /**
     * Lists non-synthetic declared public method names on one type in sorted
     * order.
     *
     * @param type class or interface to inspect
     * @return sorted public method names
     */
    private static List<String> declaredPublicMethods(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                .map(method -> method.getName())
                .sorted()
                .toList();
    }

    /**
     * Lists non-synthetic declared protected method names on one type in sorted
     * order.
     *
     * @param type class or interface to inspect
     * @return sorted protected method names
     */
    private static List<String> declaredProtectedMethods(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isProtected(method.getModifiers()))
                .map(method -> method.getName())
                .sorted()
                .toList();
    }

    /**
     * Lists non-synthetic public or protected declared field names on one type
     * in sorted order.
     *
     * @param type class or interface to inspect
     * @return sorted exposed field names
     */
    private static List<String> exposedFields(Class<?> type) {
        return Arrays.stream(type.getDeclaredFields())
                .filter(field -> !field.isSynthetic()
                        && (Modifier.isPublic(field.getModifiers())
                                || Modifier.isProtected(field.getModifiers())))
                .map(field -> field.getName())
                .sorted()
                .toList();
    }

    /**
     * Lists non-synthetic public or protected declared nested type simple names
     * on one type in sorted order.
     *
     * @param type class or interface to inspect
     * @return sorted exposed nested type simple names
     */
    private static List<String> exposedNestedTypes(Class<?> type) {
        return Arrays.stream(type.getDeclaredClasses())
                .filter(nested -> !nested.isSynthetic()
                        && (Modifier.isPublic(nested.getModifiers())
                                || Modifier.isProtected(nested.getModifiers())))
                .map(Class::getSimpleName)
                .sorted()
                .toList();
    }

    /**
     * Lists non-synthetic declared methods matching one simple name.
     *
     * @param type       class or interface to inspect
     * @param methodName simple method name to locate
     * @return matching declared method names
     */
    private static List<String> declaredMethodsNamed(Class<?> type, String methodName) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(method -> !method.isSynthetic())
                .map(method -> method.getName())
                .filter(methodName::equals)
                .toList();
    }

    /**
     * Scans one Java source file or every Java source beneath a directory and
     * rejects code-token references to a forbidden simple type name, catching
     * wildcard imports and fully qualified uses in addition to explicit imports.
     *
     * @param sourcePath        source file or directory to scan
     * @param forbiddenTypeName simple type name that must not appear in code tokens
     * @throws IOException if a source file cannot be read
     */
    private static void assertNoTypeReference(Path sourcePath, String forbiddenTypeName) throws IOException {
        Pattern reference = Pattern.compile("\\b" + Pattern.quote(forbiddenTypeName) + "\\b");
        for (Path file : javaSourcesUnder(sourcePath)) {
            String code = codeTokensOnly(Files.readString(file));
            assertFalse(
                    reference.matcher(code).find(),
                    () -> file + " references " + forbiddenTypeName);
        }
    }

    /**
     * Verifies a named nested seam exists and remains package-private rather than
     * public or protected.
     *
     * @param nestedTypes declared nested types keyed by simple name
     * @param typeName    expected nested seam name
     */
    private static void assertPackagePrivateNestedType(Map<String, Class<?>> nestedTypes, String typeName) {
        Class<?> nestedType = nestedTypes.get(typeName);
        assertNotNull(nestedType, () -> "Expected nested seam " + typeName);
        int modifiers = nestedType.getModifiers();
        assertAll(
                () -> assertFalse(Modifier.isPublic(modifiers), () -> typeName + " must not be public"),
                () -> assertFalse(Modifier.isProtected(modifiers), () -> typeName + " must not be protected"),
                () -> assertFalse(Modifier.isPrivate(modifiers), () -> typeName + " must not be private"));
    }

    /**
     * Verifies a concrete type remains package-private and {@code final}
     * without exposing public or protected constructors, methods, fields, or
     * nested types.
     *
     * @param type class to inspect
     */
    private static void assertPackagePrivateFinalType(Class<?> type) {
        assertPackagePrivateFinalType(type, Set.of());
    }

    /**
     * Verifies a concrete type remains package-private and {@code final}
     * without exposing public or protected constructors, fields, nested types,
     * protected methods, or public methods outside {@code allowedPublicMethods}.
     *
     * @param type                 class to inspect
     * @param allowedPublicMethods exact set of permitted declared public method names
     */
    private static void assertPackagePrivateFinalType(Class<?> type, Set<String> allowedPublicMethods) {
        String typeName = type.getSimpleName();
        int modifiers = type.getModifiers();
        List<String> expectedPublicMethods = allowedPublicMethods.stream()
                .sorted()
                .toList();
        List<String> declaredPublicMethods = declaredPublicMethods(type);
        List<String> declaredProtectedMethods = declaredProtectedMethods(type);
        List<String> exposedFields = exposedFields(type);
        List<String> exposedNestedTypes = exposedNestedTypes(type);
        assertAll(
                () -> assertFalse(type.isInterface(),
                        () -> typeName + " must remain a concrete class"),
                () -> assertTrue(Modifier.isFinal(modifiers),
                        () -> typeName + " must remain final"),
                () -> assertFalse(Modifier.isPublic(modifiers),
                        () -> typeName + " must remain package-private"),
                () -> assertFalse(Modifier.isProtected(modifiers),
                        () -> typeName + " must remain package-private"),
                () -> assertFalse(Modifier.isPrivate(modifiers),
                        () -> typeName + " must remain package-private"),
                () -> assertEquals(List.of(), exposedConstructors(type),
                        () -> typeName + " must not expose public or protected constructors"),
                () -> assertEquals(expectedPublicMethods, declaredPublicMethods,
                        () -> expectedPublicMethods.isEmpty()
                                ? typeName + " must not expose public methods"
                                : typeName + " may only declare " + expectedPublicMethods + " as public"),
                () -> assertEquals(List.of(), declaredProtectedMethods,
                        () -> typeName + " must not declare protected methods"),
                () -> assertEquals(List.of(), exposedFields,
                        () -> typeName + " must not expose public or protected fields"),
                () -> assertEquals(List.of(), exposedNestedTypes,
                        () -> typeName + " must not expose public or protected nested types"));
    }

    /**
     * Scans production Java sources and rejects a package import from every file
     * except the named owner.
     *
     * @param sourceRoot      source directory to scan recursively
     * @param confinedPackage package prefix owned by one implementation file
     * @param allowedFile     sole source file permitted to import the package
     * @throws IOException if a source file cannot be read
     */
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

    /**
     * Counts production sources declaring one Java type name.
     * Matching declarations rather than filenames also rejects package-private
     * legacy types hidden in an otherwise valid source file.
     *
     * @param sources  Java source files to scan
     * @param typeName simple type name to locate
     * @return number of source files containing a matching type declaration
     * @throws IOException if a source file cannot be read
     */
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

    /**
     * Removes comments and literals before searching for same-package type names,
     * so domain prose such as "GameData" cannot create a false source edge.
     * Newlines are preserved to keep diagnostics understandable.
     *
     * @param source complete Java source text
     * @return source-shaped text containing only code tokens and whitespace
     */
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

    /**
     * Finds every project source reachable through imports and same-package type
     * references from one root source. The walk deliberately over-approximates
     * Java compilation so newly introduced helpers cannot hide an App import.
     *
     * @param sourceRoot production source root containing the top-level package
     * @param rootSource initial workspace source
     * @return immutable set of reachable project Java sources, including the root
     * @throws IOException if project sources cannot be scanned
     */
    private static Set<Path> reachableProjectSources(Path sourceRoot, Path rootSource) throws IOException {
        return reachableProjectSources(sourceRoot, rootSource, Set.of());
    }

    /**
     * Walks project dependencies while treating established domain packages and
     * explicitly allowed external types as terminal values. This checks ownership of new module
     * helpers without imposing new rules on existing domain implementations.
     *
     * @param sourceRoot production source root
     * @param rootSource initial source to traverse
     * @param terminalPackages package or source paths whose implementation is outside this check
     * @return immutable reachable sources, including terminal dependencies
     * @throws IOException if project sources cannot be read
     */
    private static Set<Path> reachableProjectSources(
            Path sourceRoot, Path rootSource, Set<Path> terminalPackages) throws IOException {
        Map<String, Path> sourcesByType = new HashMap<String, Path>();
        Map<Path, String> typesBySource = new HashMap<Path, String>();
        Map<String, List<Path>> sourcesByPackage = new HashMap<String, List<Path>>();
        for (Path source : javaSourcesUnder(sourceRoot)) {
            String typeName = sourceRoot.relativize(source)
                    .toString()
                    .replace(source.getFileSystem().getSeparator(), ".")
                    .replaceFirst("\\.java$", "");
            sourcesByType.put(typeName, source);
            typesBySource.put(source, typeName);
            String packageName = typeName.substring(0, typeName.lastIndexOf('.'));
            sourcesByPackage.computeIfAbsent(packageName, ignored -> new java.util.ArrayList<Path>())
                    .add(source);
        }

        Pattern importedType = Pattern.compile("(?m)^\\s*import\\s+(?:static\\s+)?([\\w.]+(?:\\*)?)\\s*;");
        Set<Path> reachable = new HashSet<Path>();
        Deque<Path> pending = new ArrayDeque<Path>();
        reachable.add(rootSource);
        pending.add(rootSource);
        while (!pending.isEmpty()) {
            Path source = pending.removeFirst();
            if (terminalPackages.stream().anyMatch(source::startsWith)) {
                continue;
            }
            String contents = Files.readString(source);
            String codeContents = codeTokensOnly(contents);
            java.util.regex.Matcher imports = importedType.matcher(codeContents);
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

            // Fully qualified uses need no import, but must not let an escaped
            // implementation helper disappear from the module boundary check.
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

    /**
     * Verifies the deleted compatibility store cannot return and domain/io sources
     * remain independent of Swing UI and application lifecycle orchestration.
     *
     * @throws IOException if project sources cannot be scanned
     */
    @Test
    void legacyStoreIsAbsentAndLowerLayersDoNotImportUiOrLifecycle() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path beansRoot = sourceRoot.resolve("beans");
        Path ioRoot = sourceRoot.resolve("io");

        assertAll(
                () -> assertFalse(Files.exists(sourceRoot.resolve("io/Datastore.java"))),
                () -> assertNoImport(beansRoot, "com.kor.admiralty.ui"),
                () -> assertNoImport(ioRoot, "com.kor.admiralty.ui"),
                () -> assertNoImport(beansRoot, "javax.swing"),
                () -> assertNoImport(beansRoot, "java.awt"),
                () -> assertNoImport(ioRoot, "javax.swing"),
                () -> assertNoImport(ioRoot, "java.awt"),
                () -> assertNoImport(beansRoot, "com.kor.admiralty.AppBootstrap"),
                () -> assertNoImport(beansRoot, "com.kor.admiralty.AppSession"),
                () -> assertNoImport(ioRoot, "com.kor.admiralty.AppBootstrap"),
                () -> assertNoImport(ioRoot, "com.kor.admiralty.AppSession"),
                () -> assertNoTypeReference(beansRoot, "AppBootstrap"),
                () -> assertNoTypeReference(beansRoot, "AppSession"),
                () -> assertNoTypeReference(ioRoot, "AppBootstrap"),
                () -> assertNoTypeReference(ioRoot, "AppSession"));
    }

    /**
     * Verifies every project source reachable from the GameData Refresh root
     * remains independent of the UI package, Swing, and AWT.
     *
     * @throws IOException if project sources cannot be scanned
     */
    @Test
    void gameDataRefreshSourceClosureDoesNotReachUiSwingOrAwt() throws IOException {
        Path sourceRoot = Path.of("src");
        Path refreshRoot = sourceRoot.resolve("com/kor/admiralty/io/GameDataRefresh.java");
        Path uiRoot = sourceRoot.resolve("com/kor/admiralty/ui");
        Set<Path> reachableSources = reachableProjectSources(sourceRoot, refreshRoot);

        for (Path source : reachableSources) {
            assertFalse(source.startsWith(uiRoot), () -> "GameData Refresh source closure reaches " + source);
            assertNoImport(source, "com.kor.admiralty.ui");
            assertNoImport(source, "javax.swing");
            assertNoImport(source, "java.awt");
        }
    }

    /**
     * Verifies retired application-lifecycle types, the obsolete standalone
     * downloader, and the retired ui.workers package remain deleted and cannot
     * return as production declarations.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void retiredLifecycleAndDownloaderTypesRemainAbsent() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);

        assertAll(
                () -> assertFalse(Files.exists(sourceRoot.resolve("App.java")),
                        "Retired App source must remain deleted"),
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/workers/SwingWorkerExecutor.java")),
                        "Retired SwingWorkerExecutor source must remain deleted"),
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/StandaloneArtworkCloseListener.java")),
                        "Retired StandaloneArtworkCloseListener source must remain deleted"),
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/workers/FileDownloader.java")),
                        "Retired FileDownloader source must remain deleted"),
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/workers/UpdateDataFiles.java")),
                        "Retired UpdateDataFiles source must remain deleted"),
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/workers")),
                        "Retired ui.workers package directory must remain deleted"),
                () -> assertEquals(0, countSourcesDeclaringType(productionSources, "App"),
                        "Retired App type must not return"),
                () -> assertEquals(0, countSourcesDeclaringType(productionSources, "SwingWorkerExecutor"),
                        "Retired SwingWorkerExecutor type must not return"),
                () -> assertEquals(0, countSourcesDeclaringType(productionSources, "StandaloneArtworkCloseListener"),
                        "Retired StandaloneArtworkCloseListener type must not return"),
                () -> assertEquals(0, countSourcesDeclaringType(productionSources, "FileDownloader"),
                        "Retired FileDownloader type must not return"),
                () -> assertEquals(0, countSourcesDeclaringType(productionSources, "UpdateDataFiles"),
                        "Retired UpdateDataFiles type must not return"));
    }

    /**
     * Verifies production GameData Refresh scheduling creates one GameDataRefresh
     * during bootstrap, checks freshness on that instance, passes the exact same
     * instance to AppSession.scheduleGameDataRefresh, and dispatches through
     * AppSession's package-private Supplier seam via refreshExecutor.execute(...)
     * without Swing, AWT, or ui.workers coupling.
     *
     * @throws IOException if the lifecycle sources cannot be read
     */
    @Test
    void productionLifecycleSchedulesTheConsultedGameDataRefresh() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path sessionSource = sourceRoot.resolve("AppSession.java");
        String bootstrapCode = codeTokensOnly(Files.readString(sourceRoot.resolve("AppBootstrap.java")));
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
                () -> assertTrue(
                        Pattern.compile("\\bAppSession\\s*::\\s*scheduleGameDataRefresh\\b")
                                .matcher(bootstrapCode)
                                .find(),
                        "AppBootstrap must wire AppSession::scheduleGameDataRefresh as the production scheduler"),
                () -> assertEquals(1, bootstrapRefreshConstructions,
                        "AppBootstrap must construct exactly one GameDataRefresh instance"),
                () -> assertTrue(foundRefreshBinding,
                        "AppBootstrap must bind the single GameDataRefresh instance to a local variable"),
                () -> assertTrue(
                        foundRefreshBinding && Pattern.compile(
                                        "\\bisGameDataRefreshDue\\s*\\(\\s*" + Pattern.quote(refreshVariable) + "\\s*\\)")
                                .matcher(bootstrapCode)
                                .find(),
                        "AppBootstrap must consult freshness on the exact GameDataRefresh instance"),
                () -> assertTrue(
                        foundRefreshBinding && Pattern.compile(
                                        "\\brefreshScheduler\\s*\\.\\s*scheduleGameDataRefresh\\s*\\(\\s*\\w+\\s*,\\s*"
                                                + Pattern.quote(refreshVariable) + "\\s*\\)")
                                .matcher(bootstrapCode)
                                .find(),
                        "AppBootstrap must pass the exact consulted GameDataRefresh to refreshScheduler"),
                () -> assertTrue(foundSessionParam,
                        "AppSession must declare scheduleGameDataRefresh(GameDataRefresh)"),
                () -> assertTrue(foundSupplierOverload,
                        "AppSession must declare scheduleGameDataRefresh(Supplier<GameDataRefreshOutcome>)"),
                () -> assertTrue(
                        foundSessionParam && Pattern.compile(
                                        "\\bscheduleGameDataRefresh\\s*\\(\\s*"
                                                + Pattern.quote(sessionParam) + "\\s*::\\s*refresh\\s*\\)")
                                .matcher(sessionCode)
                                .find(),
                        "AppSession must delegate scheduleGameDataRefresh(GameDataRefresh) via refresh::refresh"),
                () -> assertTrue(
                        Pattern.compile("\\brefreshExecutor\\s*\\.\\s*execute\\s*\\(")
                                .matcher(sessionCode)
                                .find(),
                        "AppSession must dispatch refresh work via refreshExecutor.execute(...)"),
                () -> assertFalse(
                        Pattern.compile("\\brefreshExecutor\\s*\\.\\s*submit\\s*\\(")
                                .matcher(sessionCode)
                                .find(),
                        "AppSession must not dispatch refresh work via refreshExecutor.submit(...)"),
                () -> assertFalse(newRefresh.matcher(sessionCode).find(),
                        "AppSession must not reconstruct GameDataRefresh"),
                () -> assertEquals(2, scheduleOverloads.size(),
                        "AppSession must declare exactly two scheduleGameDataRefresh overloads"),
                () -> assertEquals(
                        Set.of(
                                List.of(com.kor.admiralty.io.GameDataRefresh.class),
                                List.of(java.util.function.Supplier.class)),
                        scheduleParameterLists,
                        "AppSession scheduling overloads must accept GameDataRefresh and Supplier"),
                () -> assertTrue(
                        scheduleOverloads.stream().allMatch(method -> {
                            int modifiers = method.getModifiers();
                            return !Modifier.isPublic(modifiers)
                                    && !Modifier.isProtected(modifiers)
                                    && !Modifier.isPrivate(modifiers);
                        }),
                        "Both AppSession.scheduleGameDataRefresh overloads must remain package-private"),
                () -> assertNoImport(sessionSource, "com.kor.admiralty.ui.workers"),
                () -> assertNoImport(sessionSource, "javax.swing"),
                () -> assertNoImport(sessionSource, "java.awt"),
                () -> assertNoTypeReference(sessionSource, "UpdateDataFiles"),
                () -> assertNoTypeReference(sessionSource, "SwingWorker"));
    }

    /**
     * Keeps AppBootstrap free of its retired bootstrap() compatibility method and
     * BackgroundJobs type while keeping internal startup seams package-private.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void appBootstrapExposesNoLegacyBootstrapOrPublicInternalSeams() throws IOException {
        Class<?> bootstrap = AppBootstrap.class;
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        List<String> legacyBootstrapMethods = Arrays.stream(bootstrap.getDeclaredMethods())
                .filter(method -> "bootstrap".equals(method.getName()))
                .map(method -> method.toGenericString())
                .toList();
        Map<String, Class<?>> nestedTypes = Arrays.stream(bootstrap.getDeclaredClasses())
                .collect(Collectors.toMap(Class::getSimpleName, type -> type));
        List<String> publicNestedTypes = Arrays.stream(bootstrap.getDeclaredClasses())
                .filter(type -> Modifier.isPublic(type.getModifiers()))
                .map(Class::getSimpleName)
                .sorted()
                .toList();

        assertAll(
                () -> assertEquals(List.of(), legacyBootstrapMethods,
                        "AppBootstrap must not expose retired bootstrap()"),
                () -> assertFalse(nestedTypes.containsKey("BackgroundJobs"),
                        "AppBootstrap must not declare retired BackgroundJobs"),
                () -> assertEquals(0, countSourcesDeclaringType(productionSources, "BackgroundJobs"),
                        "Retired BackgroundJobs type must not return"),
                () -> assertEquals(List.of(), publicNestedTypes,
                        "AppBootstrap internal seams must remain non-public"),
                () -> assertPackagePrivateNestedType(nestedTypes, "FreshnessChecks"),
                () -> assertPackagePrivateNestedType(nestedTypes, "ArtworkOpener"),
                () -> assertPackagePrivateNestedType(nestedTypes, "RefreshScheduler"));
    }

    /**
     * Keeps AppSession final, constructed only inside its owning package,
     * limited to its supported public method surface, and free of public static
     * mutable state.
     */
    @Test
    void appSessionRemainsFinalWithoutPublicConstructorsOrPublicStaticMutableFields() {
        Class<?> session = AppSession.class;
        List<String> publicConstructors = Arrays.stream(session.getDeclaredConstructors())
                .filter(constructor -> Modifier.isPublic(constructor.getModifiers()))
                .map(constructor -> constructor.toGenericString())
                .sorted()
                .toList();
        List<String> declaredPublicSessionMethods = Arrays.stream(session.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                .map(java.lang.reflect.Method::getName)
                .sorted()
                .toList();
        List<String> publicStaticMutableFields = Arrays.stream(session.getDeclaredFields())
                .filter(field -> !field.isSynthetic())
                .filter(field -> Modifier.isPublic(field.getModifiers())
                        && Modifier.isStatic(field.getModifiers())
                        && !Modifier.isFinal(field.getModifiers()))
                .map(field -> field.getName())
                .sorted()
                .toList();
        List<String> mutableStaticFields = Arrays.stream(session.getDeclaredFields())
                .filter(field -> !field.isSynthetic())
                .filter(field -> Modifier.isStatic(field.getModifiers())
                        && !Modifier.isFinal(field.getModifiers()))
                .map(field -> field.getName())
                .sorted()
                .toList();

        assertAll(
                () -> assertTrue(Modifier.isFinal(session.getModifiers()),
                        "AppSession must remain final"),
                () -> assertEquals(List.of(), publicConstructors,
                        "AppSession must not expose public constructors"),
                () -> assertEquals(
                        List.of("admirals", "close", "dataDirectory", "gameData", "saveAndClose", "shipArtwork"),
                        declaredPublicSessionMethods,
                        "AppSession public method surface must remain unchanged"),
                () -> assertEquals(List.of(), publicStaticMutableFields,
                        "AppSession must not expose public static mutable fields"),
                () -> assertEquals(List.of(), mutableStaticFields,
                        "AppSession must not hold mutable static fields"));
    }

    /**
     * Keeps AdmiraltyConsole free of retired static window holders, inline
     * bootstrap entry points, legacy global accessors, and design-time guards.
     *
     * @throws IOException if the AdmiraltyConsole source cannot be scanned
     */
    @Test
    void admiraltyConsoleDeclaresNoRetiredHoldersAccessorsOrDesignTimeChecks() throws IOException {
        Class<?> console = com.kor.admiralty.ui.AdmiraltyConsole.class;
        Path consoleSource = Path.of("src", "com", "kor", "admiralty", "ui", "AdmiraltyConsole.java");
        String consoleCode = codeTokensOnly(Files.readString(consoleSource));

        Set<String> retiredFields = Set.of("CONSOLE", "STATS_FRAME");
        Set<String> retiredMethods = Set.of("bootstrapApplication", "getShipDatabase", "getAdmirals");

        List<String> declaredRetiredFields = Arrays.stream(console.getDeclaredFields())
                .map(field -> field.getName())
                .filter(retiredFields::contains)
                .sorted()
                .toList();
        List<String> declaredRetiredMethods = Arrays.stream(console.getDeclaredMethods())
                .map(method -> method.getName())
                .filter(retiredMethods::contains)
                .sorted()
                .toList();

        assertAll(
                () -> assertEquals(List.of(), declaredRetiredFields,
                        "AdmiraltyConsole must not declare retired static holder fields"),
                () -> assertEquals(List.of(), declaredRetiredMethods,
                        "AdmiraltyConsole must not declare retired bootstrap or accessor methods"),
                () -> assertNoImport(consoleSource, "java.beans.Beans"),
                () -> assertFalse(
                        Pattern.compile("\\bjava\\s*\\.\\s*beans\\s*\\.\\s*Beans\\b")
                                .matcher(consoleCode)
                                .find(),
                        "AdmiraltyConsole must not reference java.beans.Beans"),
                () -> assertFalse(
                        Pattern.compile("\\bBeans\\s*\\.\\s*isDesignTime\\s*\\(")
                                .matcher(consoleCode)
                                .find(),
                        "AdmiraltyConsole must not call Beans.isDesignTime()"),
                () -> assertFalse(
                        Pattern.compile("\\bisDesignTime\\s*\\(")
                                .matcher(consoleCode)
                                .find(),
                        "AdmiraltyConsole must not call isDesignTime()"));
    }

    /**
     * Verifies Globals declares no Swing or AWT imports alongside shared constants,
     * remains a sealed utility class with a private constructor and immutable DEBUG
     * flag, and keeps AppBootstrapException final.
     *
     * @throws IOException          if the Globals source cannot be scanned
     * @throws NoSuchFieldException if {@code Globals.DEBUG} is missing
     */
    @Test
    void globalsDoesNotImportSwingOrAwt() throws IOException, NoSuchFieldException {
        Path globalsSource = Path.of("src", "com", "kor", "admiralty", "Globals.java");
        java.lang.reflect.Field debugField = Globals.class.getDeclaredField("DEBUG");
        int debugModifiers = debugField.getModifiers();
        List<java.lang.reflect.Constructor<?>> globalsConstructors = Arrays.stream(Globals.class.getDeclaredConstructors())
                .filter(constructor -> !constructor.isSynthetic())
                .toList();

        assertAll(
                () -> assertTrue(Modifier.isPublic(Globals.class.getModifiers()),
                        "Globals must remain public"),
                () -> assertTrue(Modifier.isFinal(Globals.class.getModifiers()),
                        "Globals must remain final"),
                () -> assertEquals(List.of(), exposedConstructors(Globals.class),
                        "Globals must not expose public or protected constructors"),
                () -> assertEquals(1, globalsConstructors.size(),
                        "Globals must declare only its private constructor"),
                () -> assertTrue(Modifier.isPrivate(globalsConstructors.getFirst().getModifiers()),
                        "Globals constructor must remain private"),
                () -> assertTrue(Modifier.isPublic(debugModifiers)
                                && Modifier.isStatic(debugModifiers)
                                && Modifier.isFinal(debugModifiers)
                                && debugField.getType() == boolean.class,
                        "Globals.DEBUG must remain a public static final boolean constant"),
                () -> assertTrue(Modifier.isPublic(AppBootstrapException.class.getModifiers()),
                        "AppBootstrapException must remain public"),
                () -> assertTrue(Modifier.isFinal(AppBootstrapException.class.getModifiers()),
                        "AppBootstrapException must remain final"),
                () -> assertNoImport(globalsSource, "javax.swing"),
                () -> assertNoImport(globalsSource, "java.awt"));
    }

    /**
     * Verifies the Admiral workspace and every UI helper it reaches receive
     * GameData and Ship icon rendering without consulting the application holder.
     * Application-wide bootstrap, icon acquisition, and persistence remain outside
     * this boundary.
     *
     * @throws IOException if project sources cannot be scanned
     */
    @Test
    void admiralWorkspacePathDoesNotImportApp() throws IOException {
        Path sourceRoot = Path.of("src");
        Path uiRoot = sourceRoot.resolve(Path.of("com", "kor", "admiralty", "ui"));
        Path workspaceRoot = uiRoot.resolve("panels/AdmiralPanel.java");
        Set<Path> reachableSources = reachableProjectSources(sourceRoot, workspaceRoot);

        assertAll(
                () -> assertFalse(
                        reachableSources.contains(sourceRoot.resolve("com/kor/admiralty/App.java")),
                        () -> "Admiral workspace source closure reaches App.java"),
                () -> assertNoImport(uiRoot.resolve("panels"), "com.kor.admiralty.App"));
    }

    /**
     * Verifies production exposes one stable Admiral workspace root and neither
     * the host nor console can return to a legacy or transitional root.
     *
     * @throws IOException if project sources cannot be scanned
     */
    @Test
    void soleAdmiralPanelWorkspaceIsEnforced() throws IOException {
        Path uiRoot = Path.of("src", "com", "kor", "admiralty", "ui");
        Path panelsRoot = uiRoot.resolve("panels");
        List<Path> productionSources = javaSourcesUnder(uiRoot);
        // Strings.AdmiralPanel is the established resource namespace, not a
        // workspace implementation, so the sole-root count excludes that owner.
        List<Path> workspaceTypeSources = productionSources.stream()
                .filter(path -> !path.equals(uiRoot.resolve("resources/Strings.java")))
                .collect(Collectors.toList());
        String hostSource = Files.readString(uiRoot.resolve("AdmiralWorkspaceHost.java"));
        String consoleSource = Files.readString(uiRoot.resolve("AdmiraltyConsole.java"));
        long admiralPanelFiles = productionSources.stream()
                .filter(path -> path.getFileName().toString().equals("AdmiralPanel.java"))
                .count();
        long admiralPanelDeclarations = countSourcesDeclaringType(workspaceTypeSources, "AdmiralPanel");
        long admiralPanel2Declarations = countSourcesDeclaringType(productionSources, "AdmiralPanel2");
        long admiralUiDeclarations = countSourcesDeclaringType(productionSources, "AdmiralUI");
        int hostConstructions = hostSource.split(Pattern.quote("new AdmiralPanel("), -1).length - 1;
        int hostedTabs = hostSource.split(Pattern.quote("tabs.addTab("), -1).length - 1;
        Pattern hostTabInstaller = Pattern.compile(
                "\\btabs\\s*\\.\\s*(?:add|addTab|insertTab|setComponentAt)\\s*\\(");
        Pattern consoleTabInstaller = Pattern.compile(
                "\\btabAdmirals\\s*\\.\\s*(?:add|addTab|insertTab|setComponentAt)\\s*\\(");
        long hostTabInstallations = hostTabInstaller.matcher(hostSource).results().count();
        long consoleTabInstallations = consoleTabInstaller.matcher(consoleSource).results().count();

        assertAll(
                () -> assertFalse(Files.exists(uiRoot.resolve("AdmiralPanel.java"))),
                () -> assertTrue(Files.exists(panelsRoot.resolve("AdmiralPanel.java"))),
                () -> assertEquals(1, admiralPanelFiles),
                () -> assertEquals(1, admiralPanelDeclarations),
                () -> assertEquals(0, admiralPanel2Declarations),
                () -> assertEquals(0, admiralUiDeclarations),
                () -> assertTrue(hostSource.contains("import com.kor.admiralty.ui.panels.AdmiralPanel;")),
                () -> assertEquals(1, hostConstructions),
                () -> assertEquals(1, hostedTabs),
                () -> assertEquals(1, hostTabInstallations),
                () -> assertEquals(0, consoleTabInstallations),
                () -> assertTrue(hostSource.contains("AdmiralPanel workspace = createWorkspace(admiral);")),
                () -> assertTrue(hostSource.contains("tabs.addTab(admiral.getName(), workspace);")),
                () -> assertFalse(hostSource.contains("AdmiralPanel2")),
                () -> assertTrue(consoleSource.contains("new AdmiralWorkspaceHost(")),
                () -> assertNoImport(
                        uiRoot.resolve("AdmiraltyConsole.java"),
                        "com.kor.admiralty.ui.panels"),
                () -> assertFalse(consoleSource.contains("tabAdmirals.addTab(")),
                () -> assertFalse(consoleSource.contains("new AdmiralPanel(")),
                () -> assertFalse(consoleSource.contains("AdmiralPanel2")),
                () -> assertFalse(consoleSource.contains("AdmiralUI")));
    }

    /**
     * Verifies runtime Admiral types remain independent of the JAXB wire
     * representation owned by AdmiralsStore.
     *
     * @throws IOException if the runtime source files cannot be scanned
     */
    @Test
    void runtimeAdmiralTypesDoNotImportJaxb() throws IOException {
        Path beansRoot = Path.of("src", "com", "kor", "admiralty", "beans");

        assertAll(
                () -> assertNoImport(beansRoot.resolve("Admiral.java"), "jakarta.xml.bind"),
                () -> assertNoImport(beansRoot.resolve("Admirals.java"), "jakarta.xml.bind"));
    }

    /**
     * Verifies deployment dialog markup and messages remain owned by Swing rather
     * than the Admiral domain seam.
     *
     * @throws IOException if the Admiral source cannot be scanned
     */
    @Test
    void admiralContainsNoDeploymentPresentationText() throws IOException {
        Path admiralSource = Path.of("src", "com", "kor", "admiralty", "beans", "Admiral.java");
        String source = Files.readString(admiralSource);

        assertAll(
                () -> assertFalse(source.contains("<html>")),
                () -> assertFalse(source.contains("Active ship(s) assigned")),
                () -> assertFalse(source.contains("One-time ship(s) assigned")),
                () -> assertFalse(source.contains("These ships have already been assigned.")));
    }

    /**
     * Verifies JAXB remains an implementation detail of AdmiralsStore throughout
     * production sources.
     *
     * @throws IOException if project sources cannot be scanned
     */
    @Test
    void onlyAdmiralsStoreImportsJaxb() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path admiralsStore = sourceRoot.resolve("io/AdmiralsStore.java");

        assertOnlyFileImports(sourceRoot, "jakarta.xml.bind", admiralsStore);
    }

    /**
     * Bans legacy {@code javax.xml.bind} imports and qualified references across
     * all production sources now that Admirals XML persistence uses Jakarta XML
     * Binding 4.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void productionSourcesDoNotUseLegacyJavaxXmlBind() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        assertNoImport(sourceRoot, "javax.xml.bind");

        Pattern qualifiedLegacyJaxb = Pattern.compile("\\bjavax\\s*\\.\\s*xml\\s*\\.\\s*bind\\b");
        for (Path source : javaSourcesUnder(sourceRoot)) {
            String code = codeTokensOnly(Files.readString(source));
            assertFalse(
                    qualifiedLegacyJaxb.matcher(code).find(),
                    () -> source + " must not reference legacy javax.xml.bind");
        }
    }

    /**
     * Verifies non-UI production sources standardize on {@link System.Logger}
     * rather than importing {@code java.util.logging}.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void nonUiProductionSourcesDoNotImportJavaUtilLogging() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path uiRoot = sourceRoot.resolve("ui");
        for (Path source : javaSourcesUnder(sourceRoot)) {
            if (!source.startsWith(uiRoot)) {
                assertNoImport(source, "java.util.logging");
            }
        }
    }

    /**
     * Proves ordinary wildcard imports and fully qualified helper references
     * cannot hide dependencies from the module checks; prose is not an edge.
     *
     * @param sourceRoot isolated synthetic source tree
     * @throws IOException if the fixture cannot be written or scanned
     */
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

    /**
     * Rejects retired Ship Filter declarations anywhere in production, including
     * package-private compatibility types hidden in another source file.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void retiredShipFilterDeclarationsRemainAbsent() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        // Strings.ShipSelectionPanel is a label namespace shared with the new
        // presentation, not a legacy panel or a forwarding implementation.
        List<Path> sources = javaSourcesUnder(sourceRoot);
        for (String retired : List.of(
                "ShipSelectionPanel", "ShipListPanel", "AbstractShipListModel",
                "ShipListModel", "RosterCardListModel", "ShipUsageListModel",
                "ShipRowFilter", "ShipTableModel", "IntegerComparator", "DialogSelections")) {
            List<Path> implementationSources = sources.stream()
                    .filter(path -> !retired.equals("ShipSelectionPanel")
                            || !path.equals(sourceRoot.resolve("ui/resources/Strings.java")))
                    .toList();
            assertEquals(0, countSourcesDeclaringType(implementationSources, retired),
                    () -> "Retired Ship Filter type returned: " + retired);
        }
    }

    /**
     * Rejects every retired artwork declaration across production sources, including
     * a package-private forwarding type placed outside the old resource package.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void retiredArtworkDeclarationsRemainAbsent() throws IOException {
        List<Path> sources = javaSourcesUnder(Path.of("src", "com", "kor", "admiralty"));
        for (String retired : List.of("ShipIconFactory", "GenericShipIconFactory",
                "ActualShipIconFactory", "ShipArtworkIconFactory", "IconCache", "ShipIconLoader")) {
            assertEquals(0, countSourcesDeclaringType(sources, retired),
                    () -> "Retired artwork type returned: " + retired);
        }
    }

    /**
     * Rejects a public annotation type introduced outside a module's supported seam.
     *
     * @param moduleRoot isolated synthetic module source directory
     * @throws IOException if the fixture cannot be written or scanned
     */
    @Test
    void publicAnnotationCannotBypassModuleSeamScan(@TempDir Path moduleRoot) throws IOException {
        Files.writeString(moduleRoot.resolve("UnexpectedAnnotation.java"),
                "package example; public @interface UnexpectedAnnotation {}");

        AssertionError error = assertThrows(AssertionError.class,
                () -> publicTypesUnder(moduleRoot, Set.of(), "Example"));
        assertTrue(error.getMessage().contains("UnexpectedAnnotation"));
    }

    /**
     * Limits the artwork package's public types to its application lifetime and
     * explicit operator adapter while leaving private implementation names free.
     *
     * @throws IOException if module sources cannot be scanned
     */
    @Test
    void shipArtworkModuleExposesOnlyItsNamedSeams() throws IOException {
        Path moduleRoot = Path.of("src", "com", "kor", "admiralty", "ui", "artwork");
        Set<String> entryPoints = Set.of("ShipArtwork", "Presentation", "ShipArtworkTool");
        Set<String> exposedTypes = publicTypesUnder(moduleRoot, entryPoints, "Ship Artwork");

        List<java.lang.reflect.Method> publicMethods = Arrays.stream(
                        com.kor.admiralty.ui.artwork.ShipArtwork.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .toList();
        Set<String> applicationMethods = publicMethods.stream()
                .map(method -> method.getName())
                .collect(Collectors.toSet());
        assertAll(
                () -> assertEquals(entryPoints, exposedTypes),
                () -> assertEquals(Set.of("open", "forShip", "close"), applicationMethods),
                () -> assertEquals(3, publicMethods.size(), "Only creation, lookup and close are public"),
                () -> assertTrue(Arrays.stream(com.kor.admiralty.ui.artwork.ShipArtwork.class
                        .getDeclaredConstructors()).noneMatch(constructor ->
                        Modifier.isPublic(constructor.getModifiers()))));
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Pattern operatorTool = Pattern.compile("\\bShipArtworkTool\\b");
        for (Path source : javaSourcesUnder(sourceRoot)) {
            if (!source.startsWith(moduleRoot)) {
                assertFalse(operatorTool.matcher(codeTokensOnly(Files.readString(source))).find(),
                        () -> "Application source calls the operator seam: " + source);
            }
        }
    }

    /**
     * Locks package-private headless {@code ShipArtworkCore}, all headless core helpers,
     * and {@code ShipArtworkTool} free of Swing, JavaFX, and {@code ShipArtwork} facade
     * coupling, and keeps {@code com.kor.admiralty.ui.artwork} free of {@code ui.resources}
     * imports (ADR-0008).
     *
     * @throws IOException            if module sources cannot be scanned
     * @throws ClassNotFoundException if {@code ShipArtworkCore} cannot be loaded
     */
    @Test
    void headlessShipArtworkCoreAndToolRemainFreeOfSwingJavaFxAndPresentationFacade()
            throws IOException, ClassNotFoundException {
        Path moduleRoot = Path.of("src", "com", "kor", "admiralty", "ui", "artwork");
        Class<?> core = Class.forName("com.kor.admiralty.ui.artwork.ShipArtworkCore");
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
        assertNoImport(moduleRoot, "com.kor.admiralty.ui.resources");

        for (String fileName : headlessSources) {
            Path source = moduleRoot.resolve(fileName);
            assertAll(
                    () -> assertTrue(Files.isRegularFile(source), () -> "Missing headless artwork source: " + source),
                    () -> assertNoImport(source, "javax.swing"),
                    () -> assertNoImport(source, "javafx"),
                    () -> assertNoImport(source, "com.kor.admiralty.ui.artwork.ShipArtwork"),
                    () -> assertNoTypeReference(source, "ShipArtwork"),
                    () -> assertNoTypeReference(source, "ArtworkHandle"));
        }

        Path facadeSource = moduleRoot.resolve("ShipArtwork.java");
        for (String engineHelper : List.of(
                "ArtworkComposition", "ArtworkPng", "ArtworkTiming",
                "GithubArtwork", "LegacyArtworkMigration", "ShipArtworkArchive")) {
            assertNoTypeReference(facadeSource, engineHelper);
        }
    }

    /**
     * Keeps the headless projection and its helpers inside the presentation
     * module, with domain values as its only project dependencies. The source
     * closure follows new helpers without prescribing their private names.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void headlessShipFilterImplementationStaysInsideItsModule() throws IOException {
        Path sourceRoot = Path.of("src");
        Path projectRoot = sourceRoot.resolve("com/kor/admiralty");
        Path moduleRoot = projectRoot.resolve("ui/shipfilter");
        Set<Path> domainPackages = Set.of(projectRoot.resolve("beans"), projectRoot.resolve("enums"));
        for (String entryPoint : List.of("ShipFilter.java", "ShipFilters.java")) {
            for (Path source : reachableProjectSources(sourceRoot, moduleRoot.resolve(entryPoint), domainPackages)) {
                assertTrue(source.startsWith(moduleRoot)
                                || domainPackages.stream().anyMatch(source::startsWith),
                        () -> "Headless Ship Filter reaches presentation implementation outside its module: " + source);
                if (source.startsWith(moduleRoot)) {
                    assertNoImport(source, "javax.swing");
                    assertNoImport(source, "java.awt");
                }
            }
        }
    }

    /**
     * Confines Swing filtering helpers, including {@code ShipDetailsPanel} and
     * {@code TraitColumnList}, to the same module while preserving the
     * established domain, artwork, resource, and renderer dependencies. A new
     * helper outside that boundary fails regardless of its implementation name.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void swingShipFilterImplementationStaysInsideItsModule() throws IOException {
        Path sourceRoot = Path.of("src");
        Path projectRoot = sourceRoot.resolve("com/kor/admiralty");
        Path moduleRoot = projectRoot.resolve("ui/shipfilter");
        Set<Path> existingDependencies = Set.of(
                projectRoot.resolve("beans"), projectRoot.resolve("enums"),
                projectRoot.resolve("ui/resources/Images.java"),
                projectRoot.resolve("ui/resources/Strings.java"),
                projectRoot.resolve("ui/resources/Swing.java"),
                projectRoot.resolve("ui/artwork/ShipArtwork.java"),
                projectRoot.resolve("ui/renderers/RosterCardCellRenderer.java"),
                projectRoot.resolve("ui/renderers/ShipCellRenderer.java"),
                projectRoot.resolve("ui/renderers/StarshipTraitCellRenderer.java"),
                projectRoot.resolve("ui/renderers/UsageCountCellRenderer.java"));
        for (String entryPoint : List.of("ShipFilterView.java", "ShipFilterViews.java")) {
            for (Path source : reachableProjectSources(sourceRoot, moduleRoot.resolve(entryPoint), existingDependencies)) {
                assertTrue(source.startsWith(moduleRoot)
                                || existingDependencies.stream().anyMatch(source::startsWith),
                        () -> "Swing Ship Filter reaches implementation outside its module: " + source);
            }
        }
    }

    /**
     * Allows only the agreed public entry points in the Ship Filter module.
     * Internal adapters, projections, and Swing machinery may be renamed or
     * replaced freely without becoming another supported caller seam.
     *
     * @throws IOException if module sources cannot be scanned
     */
    @Test
    void shipFilterModuleExposesOnlyItsNamedPublicSeams() throws IOException {
        Path moduleRoot = Path.of("src", "com", "kor", "admiralty", "ui", "shipfilter");
        Set<String> entryPoints = Set.of("ShipFilter", "ShipFilters", "ShipFilterView", "ShipFilterViews");
        assertEquals(entryPoints, publicTypesUnder(moduleRoot, entryPoints, "Ship Filter"));
    }

    /**
     * Enforces permanent deletion of {@code JColumnList},
     * {@code JListComponentAdapter}, and {@code com.kor.admiralty.ui.ShipDetailsPanel},
     * and locks {@code ui.shipfilter.ShipDetailsPanel} and
     * {@code ui.shipfilter.TraitColumnList} as package-private {@code final}
     * module helpers.
     *
     * @throws IOException            if production sources cannot be scanned
     * @throws ClassNotFoundException if either internalized helper is missing
     */
    @Test
    void shipFilterHelpersAreInternalizedAndRetiredHelpersRemainAbsent()
            throws IOException, ClassNotFoundException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path moduleRoot = sourceRoot.resolve("ui/shipfilter");
        Path stringsFile = sourceRoot.resolve("ui/resources/Strings.java");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        List<Path> nonStringsSources = productionSources.stream()
                .filter(path -> !path.equals(stringsFile))
                .toList();
        List<Path> outsideShipFilterSources = nonStringsSources.stream()
                .filter(path -> !path.startsWith(moduleRoot))
                .toList();
        List<Path> shipDetailsPanelFiles = productionSources.stream()
                .filter(path -> path.getFileName().toString().equals("ShipDetailsPanel.java"))
                .toList();
        long retiredColumnListFiles = productionSources.stream()
                .filter(path -> path.getFileName().toString().equals("JColumnList.java"))
                .count();
        long retiredAdapterFiles = productionSources.stream()
                .filter(path -> path.getFileName().toString().equals("JListComponentAdapter.java"))
                .count();
        String stringsTokens = codeTokensOnly(Files.readString(stringsFile));

        Class<?> shipDetailsPanel = Class.forName("com.kor.admiralty.ui.shipfilter.ShipDetailsPanel");
        Class<?> traitColumnList = Class.forName("com.kor.admiralty.ui.shipfilter.TraitColumnList");

        assertAll(
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/components/JColumnList.java")),
                        "Retired ui.components.JColumnList source must remain deleted"),
                () -> assertEquals(0L, retiredColumnListFiles,
                        "Retired JColumnList.java file must not return anywhere"),
                () -> assertEquals(0L, countSourcesDeclaringType(productionSources, "JColumnList"),
                        "Retired JColumnList type must not return"),
                () -> assertNoImport(sourceRoot, "com.kor.admiralty.ui.components.JColumnList"),
                () -> assertNoTypeReference(sourceRoot, "JColumnList"),
                () -> assertThrows(ClassNotFoundException.class,
                        () -> Class.forName("com.kor.admiralty.ui.components.JColumnList")),
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/components/JListComponentAdapter.java")),
                        "Retired ui.components.JListComponentAdapter source must remain deleted"),
                () -> assertEquals(0L, retiredAdapterFiles,
                        "Retired JListComponentAdapter.java file must not return anywhere"),
                () -> assertEquals(0L, countSourcesDeclaringType(productionSources, "JListComponentAdapter"),
                        "Retired JListComponentAdapter type must not return"),
                () -> assertNoImport(sourceRoot, "com.kor.admiralty.ui.components.JListComponentAdapter"),
                () -> assertNoTypeReference(sourceRoot, "JListComponentAdapter"),
                () -> assertThrows(ClassNotFoundException.class,
                        () -> Class.forName("com.kor.admiralty.ui.components.JListComponentAdapter")),
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/ShipDetailsPanel.java")),
                        "Retired com.kor.admiralty.ui.ShipDetailsPanel source must remain deleted"),
                () -> assertEquals(List.of(moduleRoot.resolve("ShipDetailsPanel.java")), shipDetailsPanelFiles,
                        "ShipDetailsPanel must exist only inside ui.shipfilter"),
                () -> assertEquals(1L, countSourcesDeclaringType(nonStringsSources, "ShipDetailsPanel"),
                        "Exactly one production ShipDetailsPanel class may be declared"),
                () -> assertNoImport(sourceRoot, "com.kor.admiralty.ui.ShipDetailsPanel"),
                () -> {
                    for (Path file : outsideShipFilterSources) {
                        assertNoTypeReference(file, "ShipDetailsPanel");
                    }
                },
                () -> assertThrows(ClassNotFoundException.class,
                        () -> Class.forName("com.kor.admiralty.ui.ShipDetailsPanel")),
                () -> assertFalse(stringsTokens.contains("DefaultShipName"),
                        "Retired Strings.ShipDetailsPanel.DefaultShipName must remain deleted"),
                () -> assertFalse(stringsTokens.contains("DefaultSpecialAbility"),
                        "Retired Strings.ShipDetailsPanel.DefaultSpecialAbility must remain deleted"),
                () -> assertPackagePrivateFinalType(shipDetailsPanel),
                () -> assertEquals(javax.swing.JPanel.class, shipDetailsPanel.getSuperclass(),
                        "ShipDetailsPanel must remain a JPanel"),
                () -> assertEquals(1L, countSourcesDeclaringType(productionSources, "TraitColumnList"),
                        "Exactly one production TraitColumnList class may be declared"),
                () -> assertPackagePrivateFinalType(traitColumnList, Set.of("getScrollableTracksViewportWidth")),
                () -> assertEquals(javax.swing.JList.class, traitColumnList.getSuperclass(),
                        "TraitColumnList must remain a JList"));
    }

    /**
     * Verifies no production workspace panel under {@code ui.panels} references
     * either retired Ship Filter selection panel.
     *
     * @throws IOException if panel sources cannot be scanned
     */
    @Test
    void rosterSelectionAdapterDoesNotReferenceLegacyPanels() throws IOException {
        Path panelsRoot = Path.of("src", "com", "kor", "admiralty", "ui", "panels");

        assertAll(
                () -> assertFalse(javaSourcesUnder(panelsRoot).isEmpty(),
                        "Expected production sources under ui.panels"),
                () -> assertNoTypeReference(panelsRoot, "ShipSelectionPanel"),
                () -> assertNoTypeReference(panelsRoot, "ShipListPanel"));
    }

    /**
     * Verifies the retired Special Ability packages, compatibility parser types,
     * and function-string helper cannot return to production sources.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void retiredSpecialAbilityPackagesAndTypesRemainAbsent() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        String stringsSource = Files.readString(sourceRoot.resolve("ui/resources/Strings.java"));

        assertAll(
                () -> assertFalse(Files.exists(sourceRoot.resolve("rules"))),
                () -> assertFalse(Files.exists(sourceRoot.resolve("rewards"))),
                () -> assertFalse(Files.exists(sourceRoot.resolve("io/ruleparser"))),
                () -> assertFalse(Files.exists(sourceRoot.resolve("beans/ScoringEffects.java"))),
                () -> assertFalse(Files.exists(sourceRoot.resolve("enums/RuleType.java"))),
                () -> assertFalse(Files.exists(sourceRoot.resolve("io/SpecialAbilityParser.java"))),
                () -> assertFalse(Files.exists(sourceRoot.resolve("io/SpecialAbilityParser2.java"))),
                () -> assertEquals(0, countSourcesDeclaringType(productionSources, "ScoringEffects")),
                () -> assertEquals(0, countSourcesDeclaringType(productionSources, "RuleType")),
                () -> assertEquals(0, countSourcesDeclaringType(productionSources, "SpecialAbilityParser")),
                () -> assertEquals(0, countSourcesDeclaringType(productionSources, "SpecialAbilityParser2")),
                () -> assertFalse(stringsSource.contains("toFunctionString(")));
    }

    /**
     * Keeps SpecialAbility a final, non-Comparable domain value with its exact
     * public seam and no UI, Swing, or AWT imports.
     *
     * @throws IOException if the SpecialAbility source cannot be scanned
     */
    @Test
    void specialAbilityRemainsAClosedDomainValueWithoutUiImports() throws IOException {
        Class<?> ability = com.kor.admiralty.beans.SpecialAbility.class;
        Path abilitySource = Path.of("src", "com", "kor", "admiralty", "beans", "SpecialAbility.java");
        List<String> declaredPublicMethods = Arrays.stream(ability.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                .map(method -> method.getName())
                .sorted()
                .toList();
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
                () -> assertTrue(Arrays.stream(ability.getDeclaredConstructors())
                                .noneMatch(constructor -> Modifier.isPublic(constructor.getModifiers())
                                        || Modifier.isProtected(constructor.getModifiers())),
                        "SpecialAbility must only be constructed through factory methods"),
                () -> assertEquals(expectedPublicMethods, declaredPublicMethods,
                        "Unexpected public SpecialAbility API"),
                () -> assertNoImport(abilitySource, "com.kor.admiralty.ui"),
                () -> assertNoImport(abilitySource, "javax.swing"),
                () -> assertNoImport(abilitySource, "java.awt"));
    }

    /**
     * Verifies UI production sources never reference AdmiralsStore, keeping XML
     * persistence outside the presentation layer while still permitting
     * AdmiralsStoreException at the desktop launch boundary.
     *
     * @throws IOException if UI sources cannot be scanned
     */
    @Test
    void uiSourcesDoNotReferenceAdmiralsStore() throws IOException {
        assertNoTypeReference(Path.of("src", "com", "kor", "admiralty", "ui"), "AdmiralsStore");
    }

    /**
     * Keeps AdmiralsStore and AdmiralsStoreException final, restricts
     * AdmiralsStore's public surface to XML persistence, forbids retained
     * Marshaller or Unmarshaller fields, and ensures single-file atomic
     * replacement remains delegated rather than duplicated inside AdmiralsStore.
     */
    @Test
    void admiralsStoreRemainsFinalWithMinimalXmlPersistenceSurface() {
        Class<?> store = com.kor.admiralty.io.AdmiralsStore.class;
        Class<?> exception = com.kor.admiralty.io.AdmiralsStoreException.class;
        List<String> declaredPublicMethods = Arrays.stream(store.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                .map(method -> method.getName())
                .sorted()
                .toList();
        List<String> statefulJaxbFields = Arrays.stream(store.getDeclaredFields())
                .filter(field -> !field.isSynthetic())
                .filter(field -> jakarta.xml.bind.Marshaller.class.isAssignableFrom(field.getType())
                        || jakarta.xml.bind.Unmarshaller.class.isAssignableFrom(field.getType()))
                .map(field -> field.getName())
                .sorted()
                .toList();
        List<String> retiredNestedFileMovers = Arrays.stream(store.getDeclaredClasses())
                .filter(nested -> !nested.isSynthetic())
                .map(Class::getSimpleName)
                .filter("FileMover"::equals)
                .toList();
        List<String> retiredInstallMethods = declaredMethodsNamed(store, "installWithRollback");

        assertAll(
                () -> assertTrue(Modifier.isFinal(store.getModifiers()),
                        "AdmiralsStore must remain final"),
                () -> assertTrue(Modifier.isFinal(exception.getModifiers()),
                        "AdmiralsStoreException must remain final"),
                () -> assertEquals(List.of("loadOrCreate", "save"), declaredPublicMethods,
                        "AdmiralsStore must declare only loadOrCreate and save as public methods"),
                () -> assertEquals(List.of(), statefulJaxbFields,
                        "AdmiralsStore must not retain Marshaller or Unmarshaller fields"),
                () -> assertEquals(List.of(), retiredNestedFileMovers,
                        "AdmiralsStore must not declare a nested FileMover type"),
                () -> assertEquals(List.of(), retiredInstallMethods,
                        "AdmiralsStore must not declare an installWithRollback method"));
    }

    /**
     * Keeps RosterTextTransfer a final utility class exposing only exportShips
     * and importShips without JAXB, UI, Swing, or AWT imports.
     *
     * @throws IOException if the RosterTextTransfer source cannot be scanned
     */
    @Test
    void rosterTextTransferRemainsAFinalUtilityWithoutJaxbOrUiImports() throws IOException {
        Class<?> transfer = com.kor.admiralty.io.RosterTextTransfer.class;
        Path transferSource = Path.of("src", "com", "kor", "admiralty", "io", "RosterTextTransfer.java");
        List<String> declaredPublicMethods = Arrays.stream(transfer.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                .map(method -> method.getName())
                .sorted()
                .toList();

        assertAll(
                () -> assertTrue(Modifier.isFinal(transfer.getModifiers()),
                        "RosterTextTransfer must remain final"),
                () -> assertTrue(Arrays.stream(transfer.getDeclaredConstructors())
                                .noneMatch(constructor -> Modifier.isPublic(constructor.getModifiers())
                                        || Modifier.isProtected(constructor.getModifiers())),
                        "RosterTextTransfer must not expose public or protected constructors"),
                () -> assertEquals(List.of("exportShips", "importShips"), declaredPublicMethods,
                        "RosterTextTransfer must declare only exportShips and importShips as public methods"),
                () -> assertNoImport(transferSource, "jakarta.xml.bind"),
                () -> assertNoImport(transferSource, "com.kor.admiralty.ui"),
                () -> assertNoImport(transferSource, "javax.swing"),
                () -> assertNoImport(transferSource, "java.awt"));
    }

    /**
     * Keeps AtomicFileReplacement a closed final utility class exposing only its
     * two static replace overloads and two public functional interfaces without
     * JAXB, UI, Swing, or AWT imports.
     *
     * @throws IOException          if the AtomicFileReplacement source cannot be scanned
     * @throws NoSuchMethodException if an expected functional-interface method is missing
     */
    @Test
    void atomicFileReplacementRemainsAFinalUtilityWithoutJaxbOrUiImports()
            throws IOException, NoSuchMethodException {
        Class<?> replacement = com.kor.admiralty.io.AtomicFileReplacement.class;
        Class<?> contentWriter = com.kor.admiralty.io.AtomicFileReplacement.ContentWriter.class;
        Class<?> fileMover = com.kor.admiralty.io.AtomicFileReplacement.FileMover.class;
        Path ioRoot = Path.of("src", "com", "kor", "admiralty", "io");
        Path replacementSource = ioRoot.resolve("AtomicFileReplacement.java");
        List<java.lang.reflect.Method> declaredPublicMethods = Arrays.stream(replacement.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                .toList();
        List<String> declaredPublicMethodNames = declaredPublicMethods.stream()
                .map(method -> method.getName())
                .sorted()
                .toList();
        Set<List<Class<?>>> replaceParameterTypes = declaredPublicMethods.stream()
                .map(method -> List.of(method.getParameterTypes()))
                .collect(Collectors.toSet());
        Set<String> exposedNestedTypes = Arrays.stream(replacement.getDeclaredClasses())
                .filter(nested -> !nested.isSynthetic())
                .filter(nested -> Modifier.isPublic(nested.getModifiers())
                        || Modifier.isProtected(nested.getModifiers()))
                .map(Class::getSimpleName)
                .collect(Collectors.toSet());
        java.lang.reflect.Method writeMethod = contentWriter.getDeclaredMethod("write", java.io.OutputStream.class);
        java.lang.reflect.Method moveMethod = fileMover.getDeclaredMethod(
                "move", Path.class, Path.class, java.nio.file.CopyOption[].class);

        assertAll(
                () -> assertTrue(Modifier.isFinal(replacement.getModifiers()),
                        "AtomicFileReplacement must remain final"),
                () -> assertEquals(List.of(), exposedConstructors(replacement),
                        "AtomicFileReplacement must not expose public or protected constructors"),
                () -> assertEquals(List.of("replace", "replace"), declaredPublicMethodNames,
                        "AtomicFileReplacement must declare only the two replace overloads as public methods"),
                () -> assertTrue(declaredPublicMethods.stream()
                                .allMatch(method -> Modifier.isStatic(method.getModifiers())),
                        "AtomicFileReplacement replace overloads must remain static"),
                () -> assertEquals(
                        Set.of(
                                List.of(Path.class, contentWriter),
                                List.of(Path.class, contentWriter, fileMover)),
                        replaceParameterTypes,
                        "AtomicFileReplacement replace overloads must match the settled seam signatures"),
                () -> assertEquals(Set.of("ContentWriter", "FileMover"), exposedNestedTypes,
                        "AtomicFileReplacement must expose only ContentWriter and FileMover"),
                () -> assertTrue(Modifier.isPublic(contentWriter.getModifiers())
                                && contentWriter.isInterface()
                                && contentWriter.isAnnotationPresent(FunctionalInterface.class),
                        "ContentWriter must remain a public @FunctionalInterface"),
                () -> assertEquals(void.class, writeMethod.getReturnType(),
                        "ContentWriter.write must return void"),
                () -> assertTrue(Modifier.isPublic(fileMover.getModifiers())
                                && fileMover.isInterface()
                                && fileMover.isAnnotationPresent(FunctionalInterface.class),
                        "FileMover must remain a public @FunctionalInterface"),
                () -> assertEquals(void.class, moveMethod.getReturnType(),
                        "FileMover.move must return void"),
                () -> assertTrue(moveMethod.isVarArgs(),
                        "FileMover.move must accept varargs CopyOption"),
                () -> assertNoImport(replacementSource, "jakarta.xml.bind"),
                () -> assertNoUiImports(ioRoot, List.of("AtomicFileReplacement.java")));
    }

    /**
     * Ensures ShipArtworkArchive delegates single-file replacement and rollback
     * to AtomicFileReplacement rather than retaining a nested FileMover,
     * duplicated installWithRollback method, or fixed sibling filenames.
     *
     * @throws ClassNotFoundException if ShipArtworkArchive cannot be loaded
     */
    @Test
    void shipArtworkArchiveDelegatesSingleFileReplacementWithoutLocalDuplication()
            throws ClassNotFoundException {
        Class<?> archive = Class.forName("com.kor.admiralty.ui.artwork.ShipArtworkArchive");
        List<String> retiredNestedFileMovers = Arrays.stream(archive.getDeclaredClasses())
                .filter(nested -> !nested.isSynthetic())
                .map(Class::getSimpleName)
                .filter("FileMover"::equals)
                .toList();
        List<String> retiredInstallMethods = declaredMethodsNamed(archive, "installWithRollback");
        Set<String> retiredFilenameConstants = Set.of("REPLACEMENT_FILENAME", "BACKUP_FILENAME");
        List<String> declaredRetiredFilenameFields = Arrays.stream(archive.getDeclaredFields())
                .filter(field -> !field.isSynthetic())
                .map(field -> field.getName())
                .filter(retiredFilenameConstants::contains)
                .sorted()
                .toList();

        assertAll(
                () -> assertEquals(List.of(), retiredNestedFileMovers,
                        "ShipArtworkArchive must not declare a nested FileMover type"),
                () -> assertEquals(List.of(), retiredInstallMethods,
                        "ShipArtworkArchive must not declare an installWithRollback method"),
                () -> assertEquals(List.of(), declaredRetiredFilenameFields,
                        "ShipArtworkArchive must not declare REPLACEMENT_FILENAME or BACKUP_FILENAME"));
    }

    /**
     * Keeps AdmiralsStore hidden behind AppSession's package-private
     * AdmiralsSaver seam so UI and external callers cannot reach XML
     * persistence through AppSession.
     */
    @Test
    void appSessionDoesNotExposeAdmiralsStoreAndKeepsAdmiralsSaverPackagePrivate() {
        Class<?> session = AppSession.class;
        List<String> admiralsStoreMethods = Arrays.stream(session.getDeclaredMethods())
                .filter(method -> "admiralsStore".equals(method.getName()))
                .map(method -> method.toGenericString())
                .toList();
        Map<String, Class<?>> nestedTypes = Arrays.stream(session.getDeclaredClasses())
                .collect(Collectors.toMap(Class::getSimpleName, type -> type));

        assertAll(
                () -> assertEquals(List.of(), admiralsStoreMethods,
                        "AppSession must not declare admiralsStore()"),
                () -> assertPackagePrivateNestedType(nestedTypes, "AdmiralsSaver"));
    }

    /**
     * Limits the io package's public types to its thirteen agreed seams while
     * keeping GameDataLoadException final and leaving internal ingestion and
     * refresh helpers package-private.
     *
     * @throws IOException if io sources cannot be scanned
     */
    @Test
    void ioModuleExposesOnlyItsThirteenNamedPublicSeams() throws IOException {
        Path ioRoot = Path.of("src", "com", "kor", "admiralty", "io");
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
                () -> assertTrue(Modifier.isFinal(com.kor.admiralty.io.GameDataLoadException.class.getModifiers()),
                        "GameDataLoadException must remain final"));
    }

    /**
     * Verifies the retired public CSV parsers remain deleted as source files
     * and cannot return as type declarations anywhere in production sources.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void retiredCsvParsersRemainAbsent() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        for (String retired : List.of(
                "AssignmentsParser",
                "EventsParser",
                "RenamedShipParser",
                "ShipDatabaseParser",
                "TraitsParser")) {
            long matchingFiles = productionSources.stream()
                    .filter(path -> path.getFileName().toString().equals(retired + ".java"))
                    .count();
            long declaringSources = countSourcesDeclaringType(productionSources, retired);
            assertAll(
                    () -> assertFalse(Files.exists(sourceRoot.resolve("io/" + retired + ".java")),
                            () -> "Retired CSV parser source must remain deleted: " + retired),
                    () -> assertEquals(0L, matchingFiles,
                            () -> "Retired CSV parser file must not return anywhere: " + retired),
                    () -> assertEquals(0L, declaringSources,
                            () -> "Retired CSV parser type must not return: " + retired));
        }
    }

    /**
     * Verifies Markdown-to-HTML rendering through txtmark remains confined to
     * StarshipTraitCellRenderer throughout production sources.
     *
     * @throws IOException if project sources cannot be scanned
     */
    @Test
    void onlyStarshipTraitCellRendererImportsTxtmark() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path traitRenderer = sourceRoot.resolve("ui/renderers/StarshipTraitCellRenderer.java");

        assertOnlyFileImports(sourceRoot, "com.github.rjeschke.txtmark", traitRenderer);
    }

    /**
     * Locks {@code com.kor.admiralty.ui.renderers} to its four public final
     * concrete renderers with private final fields and zero protected members,
     * seals {@code BasicShipCellRenderer} to {@code ShipCellRenderer} and
     * {@code StarshipTraitCellRenderer}, and prevents {@code CustomHTMLEditorKit},
     * {@code setShip}, and {@code setUsageRow} from returning.
     *
     * @throws IOException            if production sources cannot be scanned
     * @throws ClassNotFoundException if expected renderer classes cannot be loaded
     */
    @Test
    void uiRenderersExposesOnlyClosedFinalRenderersAndRetiresCustomHtmlEditorKit()
            throws IOException, ClassNotFoundException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path renderersRoot = sourceRoot.resolve("ui/renderers");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        Set<String> expectedPublicRendererTypes = Set.of(
                "ShipCellRenderer",
                "StarshipTraitCellRenderer",
                "UsageCountCellRenderer",
                "RosterCardCellRenderer");
        Set<String> exposedRendererTypes = publicTypesUnder(
                renderersRoot, expectedPublicRendererTypes, "ui.renderers");

        Class<?> shipRenderer = com.kor.admiralty.ui.renderers.ShipCellRenderer.class;
        Class<?> traitRenderer = com.kor.admiralty.ui.renderers.StarshipTraitCellRenderer.class;
        Class<?> usageRenderer = com.kor.admiralty.ui.renderers.UsageCountCellRenderer.class;
        Class<?> rosterCardRenderer = com.kor.admiralty.ui.renderers.RosterCardCellRenderer.class;
        Class<?> basicRenderer = Class.forName("com.kor.admiralty.ui.renderers.BasicShipCellRenderer");
        Class<?> presentation = Class.forName("com.kor.admiralty.ui.renderers.RosterCardPresentation");

        assertEquals(expectedPublicRendererTypes, exposedRendererTypes,
                "ui.renderers must expose only its four concrete renderers as public types");

        for (Class<?> rendererType : List.of(
                shipRenderer,
                traitRenderer,
                usageRenderer,
                rosterCardRenderer)) {
            String typeName = rendererType.getSimpleName();
            int modifiers = rendererType.getModifiers();
            List<String> nonPrivateFinalFields = Arrays.stream(rendererType.getDeclaredFields())
                    .filter(field -> !field.isSynthetic())
                    .filter(field -> !Modifier.isPrivate(field.getModifiers())
                            || !Modifier.isFinal(field.getModifiers()))
                    .map(field -> field.getName())
                    .sorted()
                    .toList();
            assertAll(
                    () -> assertTrue(Modifier.isPublic(modifiers),
                            () -> typeName + " must remain public"),
                    () -> assertTrue(Modifier.isFinal(modifiers),
                            () -> typeName + " must remain final"),
                    () -> assertEquals(List.of(), nonPrivateFinalFields,
                            () -> typeName + " must declare only private final fields"));
        }

        int basicModifiers = basicRenderer.getModifiers();
        Set<Class<?>> permittedSubclasses = basicRenderer.getPermittedSubclasses() == null
                ? Set.of()
                : Set.of(basicRenderer.getPermittedSubclasses());
        List<java.lang.reflect.Constructor<?>> basicConstructors = Arrays.stream(basicRenderer.getDeclaredConstructors())
                .filter(constructor -> !constructor.isSynthetic())
                .toList();
        assertAll(
                () -> assertFalse(Modifier.isPublic(basicModifiers),
                        "BasicShipCellRenderer must remain package-private"),
                () -> assertFalse(Modifier.isProtected(basicModifiers),
                        "BasicShipCellRenderer must remain package-private"),
                () -> assertFalse(Modifier.isPrivate(basicModifiers),
                        "BasicShipCellRenderer must remain package-private"),
                () -> assertTrue(Modifier.isAbstract(basicModifiers),
                        "BasicShipCellRenderer must remain abstract"),
                () -> assertTrue(basicRenderer.isSealed(),
                        "BasicShipCellRenderer must remain sealed"),
                () -> assertEquals(Set.of(shipRenderer, traitRenderer), permittedSubclasses,
                        "BasicShipCellRenderer must permit only ShipCellRenderer and StarshipTraitCellRenderer"),
                () -> assertFalse(basicConstructors.isEmpty(),
                        "BasicShipCellRenderer must declare a package-private constructor"),
                () -> assertEquals(List.of(), exposedConstructors(basicRenderer),
                        "BasicShipCellRenderer must not expose public or protected constructors"));

        for (Class<?> renderShipOwner : List.of(basicRenderer, shipRenderer, traitRenderer)) {
            String ownerName = renderShipOwner.getSimpleName();
            List<java.lang.reflect.Method> renderShipMethods = Arrays.stream(renderShipOwner.getDeclaredMethods())
                    .filter(method -> !method.isSynthetic() && "renderShip".equals(method.getName()))
                    .toList();
            List<String> nonPackagePrivateRenderShip = renderShipMethods.stream()
                    .filter(method -> Modifier.isPublic(method.getModifiers())
                            || Modifier.isProtected(method.getModifiers())
                            || Modifier.isPrivate(method.getModifiers()))
                    .map(method -> method.toGenericString())
                    .sorted()
                    .toList();
            assertAll(
                    () -> assertFalse(renderShipMethods.isEmpty(),
                            () -> ownerName + " must keep package-private renderShip"),
                    () -> assertEquals(List.of(), nonPackagePrivateRenderShip,
                            () -> ownerName + " renderShip methods must be package-private"));
        }

        assertPackagePrivateFinalType(presentation);

        List<Class<?>> nestedHtmlKits = Arrays.stream(traitRenderer.getDeclaredClasses())
                .filter(nested -> !nested.isSynthetic())
                .filter(javax.swing.text.html.HTMLEditorKit.class::isAssignableFrom)
                .toList();
        assertEquals(1, nestedHtmlKits.size(),
                "StarshipTraitCellRenderer must own one private static final nested HTMLEditorKit");
        Class<?> nestedHtmlKit = nestedHtmlKits.getFirst();
        int nestedKitModifiers = nestedHtmlKit.getModifiers();
        List<String> nestedKitNonPrivateFinalFields = Arrays.stream(nestedHtmlKit.getDeclaredFields())
                .filter(field -> !field.isSynthetic())
                .filter(field -> !Modifier.isPrivate(field.getModifiers())
                        || !Modifier.isFinal(field.getModifiers()))
                .map(field -> field.getName())
                .sorted()
                .toList();
        List<Integer> nestedKitConstructorArities = Arrays.stream(nestedHtmlKit.getDeclaredConstructors())
                .filter(constructor -> !constructor.isSynthetic())
                .map(java.lang.reflect.Constructor::getParameterCount)
                .sorted()
                .toList();
        assertAll(
                () -> assertTrue(Modifier.isPrivate(nestedKitModifiers),
                        "Nested HTMLEditorKit must be private"),
                () -> assertTrue(Modifier.isStatic(nestedKitModifiers),
                        "Nested HTMLEditorKit must be static"),
                () -> assertTrue(Modifier.isFinal(nestedKitModifiers),
                        "Nested HTMLEditorKit must be final"),
                () -> assertEquals(List.of(1), nestedKitConstructorArities,
                        "Nested HTMLEditorKit must not keep an unused no-arg constructor"),
                () -> assertEquals(List.of(), exposedConstructors(nestedHtmlKit),
                        "Nested HTMLEditorKit must not expose public or protected constructors"),
                () -> assertEquals(List.of(), nestedKitNonPrivateFinalFields,
                        "Nested HTMLEditorKit must declare only private final fields"),
                () -> assertEquals(List.of(), declaredMethodsNamed(nestedHtmlKit, "getDefaultStyleSheet"),
                        "Nested HTMLEditorKit must not retain unused getDefaultStyleSheet"),
                () -> assertEquals(List.of(), declaredMethodsNamed(nestedHtmlKit, "setDefaultStyleSheet"),
                        "Nested HTMLEditorKit must not retain unused setDefaultStyleSheet"));

        List<Class<?>> allRendererTypes = new ArrayList<>();
        for (Path rendererSource : javaSourcesUnder(renderersRoot)) {
            String simpleName = rendererSource.getFileName().toString().replaceFirst("\\.java$", "");
            Deque<Class<?>> pending = new ArrayDeque<>();
            pending.add(Class.forName("com.kor.admiralty.ui.renderers." + simpleName));
            while (!pending.isEmpty()) {
                Class<?> current = pending.removeFirst();
                allRendererTypes.add(current);
                for (Class<?> nested : current.getDeclaredClasses()) {
                    if (!nested.isSynthetic()) {
                        pending.addLast(nested);
                    }
                }
            }
        }
        assertFalse(allRendererTypes.isEmpty(), "Expected renderer classes under ui.renderers");

        for (Class<?> type : allRendererTypes) {
            String typeName = type.getName();
            List<String> exposedFields = Arrays.stream(type.getDeclaredFields())
                    .filter(field -> !field.isSynthetic())
                    .filter(field -> Modifier.isPublic(field.getModifiers())
                            || Modifier.isProtected(field.getModifiers()))
                    .map(field -> field.getName())
                    .sorted()
                    .toList();
            List<String> protectedConstructors = Arrays.stream(type.getDeclaredConstructors())
                    .filter(constructor -> !constructor.isSynthetic())
                    .filter(constructor -> Modifier.isProtected(constructor.getModifiers()))
                    .map(java.lang.reflect.Constructor::toGenericString)
                    .sorted()
                    .toList();
            List<String> protectedMethods = Arrays.stream(type.getDeclaredMethods())
                    .filter(method -> !method.isSynthetic())
                    .filter(method -> Modifier.isProtected(method.getModifiers()))
                    .map(java.lang.reflect.Method::getName)
                    .sorted()
                    .toList();
            List<String> exposedNestedTypes = Arrays.stream(type.getDeclaredClasses())
                    .filter(nested -> !nested.isSynthetic())
                    .filter(nested -> Modifier.isPublic(nested.getModifiers())
                            || Modifier.isProtected(nested.getModifiers()))
                    .map(Class::getSimpleName)
                    .sorted()
                    .toList();
            assertAll(
                    () -> assertEquals(List.of(), exposedFields,
                            () -> typeName + " must not declare public or protected fields"),
                    () -> assertEquals(List.of(), protectedConstructors,
                            () -> typeName + " must not declare protected constructors"),
                    () -> assertEquals(List.of(), protectedMethods,
                            () -> typeName + " must not declare protected methods"),
                    () -> assertEquals(List.of(), exposedNestedTypes,
                            () -> typeName + " must not declare public or protected nested types"),
                    () -> assertEquals(List.of(), declaredMethodsNamed(type, "setShip"),
                            () -> typeName + " must not declare retired setShip"),
                    () -> assertEquals(List.of(), declaredMethodsNamed(type, "setUsageRow"),
                            () -> typeName + " must not declare retired setUsageRow"));
        }

        long customKitFiles = productionSources.stream()
                .filter(path -> path.getFileName().toString().equals("CustomHTMLEditorKit.java"))
                .count();
        long customKitDeclarations = countSourcesDeclaringType(productionSources, "CustomHTMLEditorKit");
        assertAll(
                () -> assertFalse(Files.exists(renderersRoot.resolve("CustomHTMLEditorKit.java")),
                        "Retired CustomHTMLEditorKit source must remain deleted"),
                () -> assertEquals(0L, customKitFiles,
                        "CustomHTMLEditorKit.java must not return anywhere in production sources"),
                () -> assertEquals(0L, customKitDeclarations,
                        "CustomHTMLEditorKit type declaration must not return anywhere in production sources"),
                () -> assertNoTypeReference(sourceRoot, "CustomHTMLEditorKit"));
    }

    /**
     * Keeps StarshipTrait a final immutable domain record without UI, Swing,
     * AWT, or txtmark imports.
     *
     * @throws IOException if the StarshipTrait source cannot be scanned
     */
    @Test
    void starshipTraitRemainsAnImmutableDomainRecordWithoutUiOrTxtmarkImports() throws IOException {
        Class<?> trait = com.kor.admiralty.beans.StarshipTrait.class;
        Path traitSource = Path.of("src", "com", "kor", "admiralty", "beans", "StarshipTrait.java");

        assertAll(
                () -> assertTrue(trait.isRecord(),
                        "StarshipTrait must remain an immutable record"),
                () -> assertTrue(Modifier.isFinal(trait.getModifiers()),
                        "StarshipTrait must remain final"),
                () -> assertNoImport(traitSource, "com.kor.admiralty.ui"),
                () -> assertNoImport(traitSource, "javax.swing"),
                () -> assertNoImport(traitSource, "java.awt"),
                () -> assertNoImport(traitSource, "com.github.rjeschke.txtmark"));
    }

    /**
     * Keeps Ship a public final immutable domain class without Cloneable,
     * setters, UI imports, or retired compatibility methods.
     *
     * @throws IOException if the Ship source cannot be scanned
     */
    @Test
    void shipRemainsAFinalImmutableDomainClassWithoutSettersOrRetiredMethods() throws IOException {
        Class<?> ship = com.kor.admiralty.beans.Ship.class;
        Path shipSource = Path.of("src", "com", "kor", "admiralty", "beans", "Ship.java");
        List<String> setterMethods = Arrays.stream(ship.getDeclaredMethods())
                .map(method -> method.getName())
                .filter(name -> name.startsWith("set"))
                .sorted()
                .toList();
        Set<String> retiredMethods = Set.of("getDisplayName", "nullShip", "withTrait");
        List<String> declaredRetiredMethods = Arrays.stream(ship.getDeclaredMethods())
                .map(method -> method.getName())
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
                () -> assertNoImport(shipSource, "com.kor.admiralty.ui"),
                () -> assertNoImport(shipSource, "javax.swing"),
                () -> assertNoImport(shipSource, "java.awt"),
                () -> assertEquals(List.of(), setterMethods,
                        "Ship must not declare set* mutator methods"),
                () -> assertEquals(List.of(), declaredRetiredMethods,
                        "Ship must not declare getDisplayName, nullShip, or withTrait"));
    }

    /**
     * Keeps AssignmentTemplate and Event public final domain records without UI
     * imports or retired sentinel constants.
     *
     * @throws IOException if the record sources cannot be scanned
     */
    @Test
    void assignmentTemplateAndEventRemainImmutableDomainRecordsWithoutSentinels() throws IOException {
        Class<?> template = com.kor.admiralty.beans.AssignmentTemplate.class;
        Class<?> event = com.kor.admiralty.beans.Event.class;
        Path beansRoot = Path.of("src", "com", "kor", "admiralty", "beans");
        Path templateSource = beansRoot.resolve("AssignmentTemplate.java");
        Path eventSource = beansRoot.resolve("Event.java");
        List<String> templateSentinelFields = Arrays.stream(template.getDeclaredFields())
                .map(field -> field.getName())
                .filter("ASSIGNMENT_NONE"::equals)
                .toList();
        List<String> eventSentinelFields = Arrays.stream(event.getDeclaredFields())
                .map(field -> field.getName())
                .filter("EVENT_NONE"::equals)
                .toList();

        assertAll(
                () -> assertTrue(Modifier.isPublic(template.getModifiers()),
                        "AssignmentTemplate must remain public"),
                () -> assertTrue(Modifier.isFinal(template.getModifiers()),
                        "AssignmentTemplate must remain final"),
                () -> assertTrue(template.isRecord(),
                        "AssignmentTemplate must remain a record"),
                () -> assertNoImport(templateSource, "com.kor.admiralty.ui"),
                () -> assertNoImport(templateSource, "javax.swing"),
                () -> assertNoImport(templateSource, "java.awt"),
                () -> assertEquals(List.of(), templateSentinelFields,
                        "AssignmentTemplate must not declare ASSIGNMENT_NONE"),
                () -> assertTrue(Modifier.isPublic(event.getModifiers()),
                        "Event must remain public"),
                () -> assertTrue(Modifier.isFinal(event.getModifiers()),
                        "Event must remain final"),
                () -> assertTrue(event.isRecord(),
                        "Event must remain a record"),
                () -> assertNoImport(eventSource, "com.kor.admiralty.ui"),
                () -> assertNoImport(eventSource, "javax.swing"),
                () -> assertNoImport(eventSource, "java.awt"),
                () -> assertEquals(List.of(), eventSentinelFields,
                        "Event must not declare EVENT_NONE"));
    }

    /**
     * Verifies retired reference-model types ShipImpl, ShipComparator, and
     * AdmAssignment remain deleted as files and type declarations anywhere in
     * production sources.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void retiredReferenceModelTypesRemainAbsent() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        for (String retired : List.of("ShipImpl", "ShipComparator", "AdmAssignment")) {
            long matchingFiles = productionSources.stream()
                    .filter(path -> path.getFileName().toString().equals(retired + ".java"))
                    .count();
            long declaringSources = countSourcesDeclaringType(productionSources, retired);
            assertAll(
                    () -> assertFalse(Files.exists(sourceRoot.resolve("beans/" + retired + ".java")),
                            () -> "Retired reference-model source must remain deleted: " + retired),
                    () -> assertEquals(0L, matchingFiles,
                            () -> "Retired reference-model file must not return anywhere: " + retired),
                    () -> assertEquals(0L, declaringSources,
                            () -> "Retired reference-model type must not return: " + retired));
        }
    }

    /**
     * Verifies retired GameData and digest filename constants remain absent
     * from Globals so io remains the sole owner of reference-data filenames.
     */
    @Test
    void globalsDeclaresNoRetiredGameDataFilenameConstants() {
        Set<String> retiredConstants = Set.of(
                "FILENAME_SHIPCACHE",
                "FILENAME_EVENTS",
                "FILENAME_ASSIGNMENTS",
                "FILENAME_RENAMED",
                "FILENAME_TRAITS",
                "FILENAME_HASHES");
        List<String> declaredRetiredConstants = Arrays.stream(Globals.class.getDeclaredFields())
                .map(field -> field.getName())
                .filter(retiredConstants::contains)
                .sorted()
                .toList();

        assertEquals(List.of(), declaredRetiredConstants,
                "Globals must not declare retired GameData or digest filename constants");
    }

    /**
     * Keeps the enums package independent of UI, Swing, AWT, beans, io, and
     * application lifecycle orchestration.
     *
     * @throws IOException if enum sources cannot be scanned
     */
    @Test
    void domainEnumsDoNotImportUiSwingAwtBeansIoOrLifecycle() throws IOException {
        Path enumsRoot = Path.of("src", "com", "kor", "admiralty", "enums");

        assertAll(
                () -> assertNoImport(enumsRoot, "com.kor.admiralty.ui"),
                () -> assertNoImport(enumsRoot, "javax.swing"),
                () -> assertNoImport(enumsRoot, "java.awt"),
                () -> assertNoImport(enumsRoot, "com.kor.admiralty.beans"),
                () -> assertNoImport(enumsRoot, "com.kor.admiralty.io"),
                () -> assertNoImport(enumsRoot, "com.kor.admiralty.AppBootstrap"),
                () -> assertNoImport(enumsRoot, "com.kor.admiralty.AppSession"),
                () -> assertNoTypeReference(enumsRoot, "AppBootstrap"),
                () -> assertNoTypeReference(enumsRoot, "AppSession"));
    }

    /**
     * Verifies retired ship-usage comparator and scoring types remain absent as
     * files and declarations anywhere under production sources, and Strings
     * no longer declares the retired Shared nested namespace.
     *
     * @throws IOException if production sources cannot be scanned
     */
    @Test
    void retiredComparatorScoringAndSharedStringTypesRemainAbsent() throws IOException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        List<String> declaredSharedClasses = Arrays.stream(
                        com.kor.admiralty.ui.resources.Strings.class.getDeclaredClasses())
                .map(Class::getSimpleName)
                .filter("Shared"::equals)
                .toList();

        for (String retired : List.of(
                "DeploymentCountShipComparator",
                "LeastUsedShipComparator",
                "MostUsedShipComparator",
                "HasScore",
                "ScoreComparator")) {
            long matchingFiles = productionSources.stream()
                    .filter(path -> path.getFileName().toString().equals(retired + ".java"))
                    .count();
            long declaringSources = countSourcesDeclaringType(productionSources, retired);
            assertAll(
                    () -> assertEquals(0L, matchingFiles,
                            () -> "Retired file must not return anywhere: " + retired),
                    () -> assertEquals(0L, declaringSources,
                            () -> "Retired type must not return: " + retired));
        }
        assertEquals(List.of(), declaredSharedClasses,
                "Strings must not declare retired Shared nested class");
    }

    /**
     * Keeps Rarity free of Swing color lookup, Swing free of retired rarity
     * color fields, and sort-order enums free of comparator methods.
     */
    @Test
    void raritySwingAndSortOrderEnumsExcludeRetiredMembers() {
        List<String> rarityColorMethods = Arrays.stream(com.kor.admiralty.enums.Rarity.class.getDeclaredMethods())
                .map(method -> method.getName())
                .filter("getColor"::equals)
                .toList();
        Set<String> retiredSwingColorFields = Set.of(
                "ColorCommon",
                "ColorUncommon",
                "ColorRare",
                "ColorVeryRare",
                "ColorUltraRare",
                "ColorEpic");
        List<String> declaredSwingColorFields = Arrays.stream(
                        com.kor.admiralty.ui.resources.Swing.class.getDeclaredFields())
                .map(field -> field.getName())
                .filter(retiredSwingColorFields::contains)
                .sorted()
                .toList();
        List<String> shipSortOrderComparators = Arrays.stream(
                        com.kor.admiralty.enums.ShipSortOrder.class.getDeclaredMethods())
                .map(method -> method.getName())
                .filter("comparator"::equals)
                .toList();
        List<String> shipUsageSortOrderComparators = Arrays.stream(
                        com.kor.admiralty.enums.ShipUsageSortOrder.class.getDeclaredMethods())
                .map(method -> method.getName())
                .filter("comparator"::equals)
                .toList();

        assertAll(
                () -> assertEquals(List.of(), rarityColorMethods,
                        "Rarity must not declare retired getColor"),
                () -> assertEquals(List.of(), declaredSwingColorFields,
                        "Swing must not declare retired rarity color fields"),
                () -> assertEquals(List.of(), shipSortOrderComparators,
                        "ShipSortOrder must not declare retired comparator()"),
                () -> assertEquals(List.of(), shipUsageSortOrderComparators,
                        "ShipUsageSortOrder must not declare retired comparator()"));
    }

    /**
     * Keeps Admirals free of retired name-lookup, faction-query, and array
     * helpers, and keeps ShipUsagePanel final, package-private, non-implementing
     * of domain listener interfaces, and free of retired forwarding and refresh
     * methods.
     *
     * @throws ClassNotFoundException if ShipUsagePanel cannot be loaded
     */
    @Test
    void admiralsAndShipUsagePanelExcludeRetiredHelpersAndKeepUsageSeamsInternal()
            throws ClassNotFoundException {
        Class<?> admirals = com.kor.admiralty.beans.Admirals.class;
        Class<?> usagePanel = Class.forName("com.kor.admiralty.ui.ShipUsagePanel");

        Set<String> retiredAdmiralsMethods = Set.of(
                "findByName",
                "getFederationAdmirals",
                "getKlingonAdmirals",
                "getRomulanAdmirals",
                "getJemHadarAdmirals",
                "getPlayerFactionAdmirals",
                "toArray");
        List<String> declaredRetiredAdmiralsMethods = Arrays.stream(admirals.getDeclaredMethods())
                .map(method -> method.getName())
                .filter(retiredAdmiralsMethods::contains)
                .sorted()
                .toList();

        Set<String> retiredUsagePanelMethods = Set.of(
                "refresh",
                "setShipViewAll",
                "setShipViewFederation",
                "setShipViewKlingon",
                "setShipViewRomulan",
                "setShipViewJemHadar",
                "clearAllUsageData",
                "clearFederationUsageData",
                "clearKlingonUsageData",
                "clearRomulanUsageData",
                "clearJemHadarUsageData");
        List<String> declaredRetiredUsagePanelMethods = Arrays.stream(usagePanel.getDeclaredMethods())
                .map(method -> method.getName())
                .filter(retiredUsagePanelMethods::contains)
                .sorted()
                .toList();

        Map<String, Class<?>> nestedTypes = Arrays.stream(usagePanel.getDeclaredClasses())
                .collect(Collectors.toMap(Class::getSimpleName, type -> type));

        assertAll(
                () -> assertEquals(List.of(), declaredRetiredAdmiralsMethods,
                        "Admirals must not declare retired lookup, faction-query, or array helpers"),
                () -> assertPackagePrivateFinalType(usagePanel),
                () -> assertFalse(java.beans.PropertyChangeListener.class.isAssignableFrom(usagePanel),
                        "ShipUsagePanel must not implement PropertyChangeListener"),
                () -> assertFalse(com.kor.admiralty.beans.RosterChangeListener.class.isAssignableFrom(usagePanel),
                        "ShipUsagePanel must not implement RosterChangeListener"),
                () -> assertPackagePrivateNestedType(nestedTypes, "ClearUsageConfirmation"),
                () -> assertEquals(List.of(), declaredRetiredUsagePanelMethods,
                        "ShipUsagePanel must not declare retired forwarding or refresh methods"));
    }

    /**
     * Locks {@code ShipUsageFrame} as {@code public final} exposing only
     * {@code toggleVisibility()} and {@code dispose()} as public methods,
     * keeping its domain constructor package-private, and keeping the retired
     * {@code ComponentListener}/{@code componentShown} refresh workaround absent.
     *
     * @throws IOException if {@code ShipUsageFrame.java} cannot be read
     */
    @Test
    void shipUsageFrameExposesOnlyToggleVisibilityAndDisposeWithoutComponentShownWorkaround()
            throws IOException {
        Class<?> usageFrame = com.kor.admiralty.ui.ShipUsageFrame.class;
        int frameModifiers = usageFrame.getModifiers();
        List<java.lang.reflect.Constructor<?>> constructors = Arrays.stream(usageFrame.getDeclaredConstructors())
                .filter(constructor -> !constructor.isSynthetic())
                .toList();
        List<String> publicMethods = declaredPublicMethods(usageFrame);
        List<String> protectedMethods = declaredProtectedMethods(usageFrame);
        List<String> exposedFields = exposedFields(usageFrame);
        List<String> exposedNestedTypes = exposedNestedTypes(usageFrame);
        String code = codeTokensOnly(Files.readString(
                Path.of("src", "com", "kor", "admiralty", "ui", "ShipUsageFrame.java")));

        assertAll(
                () -> assertTrue(Modifier.isPublic(frameModifiers),
                        "ShipUsageFrame must remain public"),
                () -> assertTrue(Modifier.isFinal(frameModifiers),
                        "ShipUsageFrame must remain final"),
                () -> assertFalse(java.awt.event.ComponentListener.class.isAssignableFrom(usageFrame),
                        "ShipUsageFrame must not implement ComponentListener"),
                () -> assertEquals(1, constructors.size(),
                        "ShipUsageFrame must declare exactly one constructor"),
                () -> assertEquals(List.of(), exposedConstructors(usageFrame),
                        "ShipUsageFrame constructor must remain package-private"),
                () -> assertEquals(List.of("dispose", "toggleVisibility"), publicMethods,
                        "ShipUsageFrame must expose only dispose() and toggleVisibility() as public methods"),
                () -> assertEquals(List.of(), protectedMethods,
                        "ShipUsageFrame must not declare protected methods"),
                () -> assertEquals(List.of(), exposedFields,
                        "ShipUsageFrame must not expose public or protected fields"),
                () -> assertEquals(List.of(), exposedNestedTypes,
                        "ShipUsageFrame must not expose public or protected nested types"),
                () -> assertFalse(Pattern.compile("\\bComponentListener\\b").matcher(code).find(),
                        "ShipUsageFrame must not reference ComponentListener"),
                () -> assertFalse(Pattern.compile("\\bComponentAdapter\\b").matcher(code).find(),
                        "ShipUsageFrame must not reference ComponentAdapter"),
                () -> assertFalse(Pattern.compile("\\baddComponentListener\\b").matcher(code).find(),
                        "ShipUsageFrame must not call addComponentListener"),
                () -> assertFalse(Pattern.compile("\\bcomponentShown\\b").matcher(code).find(),
                        "ShipUsageFrame must not declare componentShown"));
    }

    /**
     * Enforces the consolidated {@code ui.panels} seam: {@code AdmiralPanel} is
     * the sole public type and exposes only its public constructor and
     * {@code dispose()}, child panels, {@code AdmiralWorkspaceDialogs}, and
     * {@code AdmiralWorkspaceActions} remain package-private without nested
     * {@code Actions} interfaces on child panels, legacy
     * {@code Beans.isDesignTime()} checks are absent, and retired UI types
     * remain deleted.
     *
     * @throws IOException            if production sources cannot be scanned
     * @throws ClassNotFoundException if an expected workspace panel type cannot be loaded
     */
    @Test
    void uiPanelsExposesOnlyAdmiralPanelAndRetiresOrphanedUiTypes()
            throws IOException, ClassNotFoundException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path panelsRoot = sourceRoot.resolve("ui/panels");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        Set<String> expectedPublicPanelsTypes = Set.of("AdmiralPanel");
        Set<String> exposedPanelsTypes = publicTypesUnder(panelsRoot, expectedPublicPanelsTypes, "ui.panels");

        Class<?> admiralPanel = com.kor.admiralty.ui.panels.AdmiralPanel.class;
        Class<?> workspaceDialogs = Class.forName("com.kor.admiralty.ui.panels.AdmiralWorkspaceDialogs");
        Class<?> workspaceActions = Class.forName("com.kor.admiralty.ui.panels.AdmiralWorkspaceActions");
        int admiralPanelModifiers = admiralPanel.getModifiers();
        int dialogsModifiers = workspaceDialogs.getModifiers();

        List<java.lang.reflect.Constructor<?>> admiralPanelConstructors = Arrays.stream(
                        admiralPanel.getDeclaredConstructors())
                .filter(constructor -> !constructor.isSynthetic())
                .toList();
        List<java.lang.reflect.Constructor<?>> publicAdmiralPanelConstructors = admiralPanelConstructors.stream()
                .filter(constructor -> Modifier.isPublic(constructor.getModifiers()))
                .toList();
        List<java.lang.reflect.Constructor<?>> packagePrivateAdmiralPanelConstructors = admiralPanelConstructors.stream()
                .filter(constructor -> !Modifier.isPublic(constructor.getModifiers())
                        && !Modifier.isProtected(constructor.getModifiers())
                        && !Modifier.isPrivate(constructor.getModifiers()))
                .toList();
        List<String> admiralPanelPublicMethods = Arrays.stream(admiralPanel.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isPublic(method.getModifiers()))
                .map(method -> method.getName())
                .sorted()
                .toList();
        List<String> admiralPanelProtectedFields = Arrays.stream(admiralPanel.getDeclaredFields())
                .filter(field -> !field.isSynthetic() && Modifier.isProtected(field.getModifiers()))
                .map(field -> field.getName())
                .sorted()
                .toList();
        List<String> admiralPanelProtectedMethods = Arrays.stream(admiralPanel.getDeclaredMethods())
                .filter(method -> !method.isSynthetic() && Modifier.isProtected(method.getModifiers()))
                .map(method -> method.getName())
                .sorted()
                .toList();

        assertAll(
                () -> assertEquals(expectedPublicPanelsTypes, exposedPanelsTypes,
                        "ui.panels must expose AdmiralPanel as its sole public type"),
                () -> assertTrue(Modifier.isPublic(admiralPanelModifiers),
                        "AdmiralPanel must remain public"),
                () -> assertTrue(Modifier.isFinal(admiralPanelModifiers),
                        "AdmiralPanel must remain final"),
                () -> assertFalse(java.beans.PropertyChangeListener.class.isAssignableFrom(admiralPanel),
                        "AdmiralPanel must not implement PropertyChangeListener"),
                () -> assertFalse(com.kor.admiralty.beans.RosterChangeListener.class.isAssignableFrom(admiralPanel),
                        "AdmiralPanel must not implement RosterChangeListener"),
                () -> assertEquals(2, admiralPanelConstructors.size(),
                        "AdmiralPanel must declare exactly two constructors"),
                () -> assertEquals(1, publicAdmiralPanelConstructors.size(),
                        "AdmiralPanel must declare exactly one public constructor"),
                () -> assertEquals(1, packagePrivateAdmiralPanelConstructors.size(),
                        "AdmiralPanel must declare exactly one package-private constructor"),
                () -> assertTrue(packagePrivateAdmiralPanelConstructors.size() == 1
                                && Arrays.asList(packagePrivateAdmiralPanelConstructors.getFirst().getParameterTypes())
                                        .contains(workspaceDialogs),
                        "AdmiralPanel package-private constructor must accept AdmiralWorkspaceDialogs"),
                () -> assertEquals(List.of("dispose"), admiralPanelPublicMethods,
                        "AdmiralPanel must expose only dispose() as a declared public method"),
                () -> assertEquals(List.of(), admiralPanelProtectedFields,
                        "AdmiralPanel must not declare protected fields"),
                () -> assertEquals(List.of(), admiralPanelProtectedMethods,
                        "AdmiralPanel must not declare protected methods"),
                () -> assertTrue(workspaceDialogs.isInterface(),
                        "AdmiralWorkspaceDialogs must remain an interface"),
                () -> assertFalse(Modifier.isPublic(dialogsModifiers),
                        "AdmiralWorkspaceDialogs must remain package-private"),
                () -> assertFalse(Modifier.isProtected(dialogsModifiers),
                        "AdmiralWorkspaceDialogs must remain package-private"),
                () -> assertFalse(Modifier.isPrivate(dialogsModifiers),
                        "AdmiralWorkspaceDialogs must remain package-private"),
                () -> assertPackagePrivateFinalType(workspaceActions));

        Set<String> interactiveChildPanels = Set.of(
                "ShipRosterPanel",
                "OneTimeShipPanel",
                "AssignmentSelectionPanel");
        for (String childName : List.of(
                "ShipRosterPanel",
                "OneTimeShipPanel",
                "AssignmentSelectionPanel",
                "StarshipTraitsPanel")) {
            Class<?> childPanel = Class.forName("com.kor.admiralty.ui.panels." + childName);
            List<String> nestedActionsTypes = Arrays.stream(childPanel.getDeclaredClasses())
                    .map(Class::getSimpleName)
                    .filter("Actions"::equals)
                    .toList();
            assertAll(
                    () -> assertPackagePrivateFinalType(childPanel),
                    () -> assertEquals(List.of(), nestedActionsTypes,
                            () -> childName + " must not declare a nested Actions type"));

            if (interactiveChildPanels.contains(childName)) {
                List<java.lang.reflect.Constructor<?>> childConstructors = Arrays.stream(
                                childPanel.getDeclaredConstructors())
                        .filter(constructor -> !constructor.isSynthetic())
                        .toList();
                assertAll(
                        () -> assertEquals(1, childConstructors.size(),
                                () -> childName + " must declare one constructor"),
                        () -> {
                            Class<?>[] parameterTypes = childConstructors.getFirst().getParameterTypes();
                            assertTrue(parameterTypes.length >= 2,
                                    () -> childName + " constructor must accept dialogs and actions");
                            assertEquals(workspaceDialogs, parameterTypes[parameterTypes.length - 2],
                                    () -> childName + " must accept AdmiralWorkspaceDialogs as penultimate parameter");
                            assertEquals(workspaceActions, parameterTypes[parameterTypes.length - 1],
                                    () -> childName + " must accept AdmiralWorkspaceActions as final parameter");
                        });
            }
        }

        assertNoImport(panelsRoot, "java.beans.Beans");
        for (Path panelSource : javaSourcesUnder(panelsRoot)) {
            String code = codeTokensOnly(Files.readString(panelSource));
            assertAll(
                    () -> assertFalse(
                            Pattern.compile("\\bjava\\s*\\.\\s*beans\\s*\\.\\s*Beans\\b").matcher(code).find(),
                            () -> panelSource + " must not reference java.beans.Beans"),
                    () -> assertFalse(
                            Pattern.compile("\\bisDesignTime\\s*\\(").matcher(code).find(),
                            () -> panelSource + " must not call isDesignTime()"));
        }

        for (String retired : List.of(
                "RosterSelectionDialog",
                "RosterCardSelections",
                "AdmAssignmentRenderer",
                "EnumCellRenderer",
                "CustomFocusTraversalPolicy")) {
            long matchingFiles = productionSources.stream()
                    .filter(path -> path.getFileName().toString().equals(retired + ".java"))
                    .count();
            long declaringSources = countSourcesDeclaringType(productionSources, retired);
            assertAll(
                    () -> assertEquals(0L, matchingFiles,
                            () -> "Retired UI file must not return anywhere: " + retired),
                    () -> assertEquals(0L, declaringSources,
                            () -> "Retired UI type must not return: " + retired));
        }

        assertFalse(Files.exists(sourceRoot.resolve("ui/DeploymentMessageFormatter.java")),
                "DeploymentMessageFormatter must remain absent from com.kor.admiralty.ui");
    }

    /**
     * Locks the sealed {@code DeploymentOutcome} hierarchy, its four validated
     * {@code DeploymentRejection} record variants, package-private
     * {@code Deployment} construction, permanent removal of
     * {@code DeploymentRejectionReason}, and UI/Swing/AWT import boundaries.
     *
     * @throws IOException if production sources cannot be scanned
     */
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

        Set<Class<?>> expectedOutcomePermits = Set.of(deployment, rejection);
        Set<Class<?>> expectedRejectionPermits = Set.of(stale, unavailable, duplicate, insufficient);
        List<String> declaredRejectionMethods = Arrays.stream(rejection.getDeclaredMethods())
                .filter(method -> !method.isSynthetic())
                .map(method -> method.getName())
                .sorted()
                .toList();
        List<String> exposedDeploymentConstructors = exposedConstructors(deployment);
        List<String> unavailableShipForwarders = declaredMethodsNamed(unavailable, "ship");
        List<String> duplicateShipForwarders = declaredMethodsNamed(duplicate, "ship");

        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path beansRoot = sourceRoot.resolve("beans");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        long retiredReasonFiles = productionSources.stream()
                .filter(path -> path.getFileName().toString().equals("DeploymentRejectionReason.java"))
                .count();
        long retiredReasonDeclarations = countSourcesDeclaringType(
                productionSources, "DeploymentRejectionReason");

        assertAll(
                () -> assertTrue(Modifier.isPublic(outcome.getModifiers()),
                        "DeploymentOutcome must remain public"),
                () -> assertTrue(outcome.isInterface(),
                        "DeploymentOutcome must remain an interface"),
                () -> assertTrue(outcome.isSealed(),
                        "DeploymentOutcome must remain sealed"),
                () -> assertEquals(expectedOutcomePermits, Set.of(outcome.getPermittedSubclasses()),
                        "DeploymentOutcome must permit only Deployment and DeploymentRejection"),
                () -> assertTrue(Modifier.isPublic(rejection.getModifiers()),
                        "DeploymentRejection must remain public"),
                () -> assertTrue(rejection.isInterface(),
                        "DeploymentRejection must remain an interface"),
                () -> assertTrue(rejection.isSealed(),
                        "DeploymentRejection must remain sealed"),
                () -> assertTrue(outcome.isAssignableFrom(rejection),
                        "DeploymentRejection must extend DeploymentOutcome"),
                () -> assertEquals(expectedRejectionPermits, Set.of(rejection.getPermittedSubclasses()),
                        "DeploymentRejection must permit only the four rejection records"),
                () -> assertEquals(List.of(), declaredRejectionMethods,
                        "DeploymentRejection must not declare legacy sentinel getters or static factories"),
                () -> assertEquals(List.of(), unavailableShipForwarders,
                        "UnavailableCard must not declare a ship() forwarding method"),
                () -> assertEquals(List.of(), duplicateShipForwarders,
                        "DuplicateCard must not declare a ship() forwarding method"),
                () -> assertTrue(Modifier.isPublic(deployment.getModifiers()),
                        "Deployment must remain public"),
                () -> assertTrue(Modifier.isFinal(deployment.getModifiers()),
                        "Deployment must remain final"),
                () -> assertTrue(outcome.isAssignableFrom(deployment),
                        "Deployment must implement DeploymentOutcome"),
                () -> assertEquals(List.of(), exposedDeploymentConstructors,
                        "Deployment must not expose public or protected constructors"),
                () -> assertFalse(Files.exists(beansRoot.resolve("DeploymentRejectionReason.java")),
                        "Retired DeploymentRejectionReason source must remain deleted"),
                () -> assertEquals(0L, retiredReasonFiles,
                        "Retired DeploymentRejectionReason file must not return anywhere"),
                () -> assertEquals(0L, retiredReasonDeclarations,
                        "Retired DeploymentRejectionReason type must not return"));

        for (Class<?> variant : List.of(stale, unavailable, duplicate, insufficient)) {
            int modifiers = variant.getModifiers();
            assertAll(
                    () -> assertTrue(Modifier.isPublic(modifiers),
                            () -> variant.getSimpleName() + " must remain public"),
                    () -> assertTrue(Modifier.isFinal(modifiers),
                            () -> variant.getSimpleName() + " must remain final"),
                    () -> assertTrue(variant.isRecord(),
                            () -> variant.getSimpleName() + " must remain a record"),
                    () -> assertTrue(rejection.isAssignableFrom(variant),
                            () -> variant.getSimpleName() + " must implement DeploymentRejection"));
        }

        assertNoUiImports(beansRoot, List.of(
                "DeploymentOutcome.java",
                "DeploymentRejection.java",
                "Deployment.java"));
    }

    /**
     * Locks {@code CompositeSolution} and {@code AssignmentSolution} as
     * {@code public final} domain types with non-public constructors, no retired
     * {@code hasCompleteRosterCardSelection} method, and no UI, Swing, or AWT
     * imports.
     */
    @Test
    void solutionTypesRemainFinalWithNonPublicConstructorsAndNoRetiredCompletenessCheck() {
        Class<?> assignmentSolution = com.kor.admiralty.beans.AssignmentSolution.class;
        Class<?> compositeSolution = com.kor.admiralty.beans.CompositeSolution.class;
        Path beansRoot = Path.of("src", "com", "kor", "admiralty", "beans");

        for (Class<?> solutionType : List.of(assignmentSolution, compositeSolution)) {
            int modifiers = solutionType.getModifiers();
            assertAll(
                    () -> assertTrue(Modifier.isPublic(modifiers),
                            () -> solutionType.getSimpleName() + " must remain public"),
                    () -> assertTrue(Modifier.isFinal(modifiers),
                            () -> solutionType.getSimpleName() + " must remain final"),
                    () -> assertEquals(List.of(), exposedConstructors(solutionType),
                            () -> solutionType.getSimpleName()
                                    + " must not expose public or protected constructors"),
                    () -> assertEquals(List.of(),
                            declaredMethodsNamed(solutionType, "hasCompleteRosterCardSelection"),
                            () -> solutionType.getSimpleName()
                                    + " must not declare retired hasCompleteRosterCardSelection"));
        }

        assertNoUiImports(beansRoot, List.of(
                "AssignmentSolution.java",
                "CompositeSolution.java"));
    }

    /**
     * Permanently rejects retired {@code com.kor.admiralty.ui.DataValidator}
     * across production sources and locks {@code com.kor.admiralty.GameDataValidator}
     * as a {@code public final} headless module exposing only {@code main},
     * {@code validate}, {@code MissingShipImage}, and {@code ValidationReport}
     * without UI, Swing, AWT, or heavyweight session dependencies.
     *
     * @throws IOException            if production sources cannot be scanned
     * @throws NoSuchMethodException  if an expected public method is missing
     */
    @Test
    void gameDataValidatorLocksHeadlessSeamAndRetiresLegacyUiDataValidator()
            throws IOException, NoSuchMethodException {
        Path sourceRoot = Path.of("src", "com", "kor", "admiralty");
        Path validatorSource = sourceRoot.resolve("GameDataValidator.java");
        List<Path> productionSources = javaSourcesUnder(sourceRoot);
        long retiredDataValidatorFiles = productionSources.stream()
                .filter(path -> path.getFileName().toString().equals("DataValidator.java"))
                .count();
        long retiredDataValidatorDeclarations = countSourcesDeclaringType(
                productionSources, "DataValidator");

        Class<?> validator = GameDataValidator.class;
        Class<?> missingShipImage = GameDataValidator.MissingShipImage.class;
        Class<?> validationReport = GameDataValidator.ValidationReport.class;
        int validatorModifiers = validator.getModifiers();
        List<java.lang.reflect.Constructor<?>> validatorConstructors = Arrays.stream(validator.getDeclaredConstructors())
                .filter(constructor -> !constructor.isSynthetic())
                .toList();
        List<String> mutableStaticFields = Arrays.stream(validator.getDeclaredFields())
                .filter(field -> !field.isSynthetic())
                .filter(field -> Modifier.isStatic(field.getModifiers())
                        && !Modifier.isFinal(field.getModifiers()))
                .map(field -> field.getName())
                .sorted()
                .toList();
        Map<String, Class<?>> nestedTypes = Arrays.stream(validator.getDeclaredClasses())
                .filter(nested -> !nested.isSynthetic())
                .collect(Collectors.toMap(Class::getSimpleName, type -> type));
        java.lang.reflect.Method mainMethod = validator.getDeclaredMethod("main", String[].class);
        java.lang.reflect.Method validateMethod = validator.getDeclaredMethod(
                "validate",
                com.kor.admiralty.io.GameData.class,
                Path.class);
        java.lang.reflect.Method hasFindingsMethod = validationReport.getDeclaredMethod("hasFindings");

        assertAll(
                () -> assertFalse(Files.exists(sourceRoot.resolve("ui/DataValidator.java")),
                        "Retired ui.DataValidator source must remain deleted"),
                () -> assertEquals(0L, retiredDataValidatorFiles,
                        "Retired DataValidator.java file must not return anywhere"),
                () -> assertEquals(0L, retiredDataValidatorDeclarations,
                        "Retired DataValidator type must not return"),
                () -> assertNoImport(sourceRoot, "com.kor.admiralty.ui.DataValidator"),
                () -> assertNoTypeReference(sourceRoot, "DataValidator"),
                () -> assertThrows(ClassNotFoundException.class,
                        () -> Class.forName("com.kor.admiralty.ui.DataValidator")),
                () -> assertTrue(Modifier.isPublic(validatorModifiers),
                        "GameDataValidator must remain public"),
                () -> assertTrue(Modifier.isFinal(validatorModifiers),
                        "GameDataValidator must remain final"),
                () -> assertEquals(List.of(), exposedConstructors(validator),
                        "GameDataValidator must not expose public or protected constructors"),
                () -> assertEquals(1, validatorConstructors.size(),
                        "GameDataValidator must declare only its private constructor"),
                () -> assertTrue(Modifier.isPrivate(validatorConstructors.getFirst().getModifiers()),
                        "GameDataValidator constructor must remain private"),
                () -> assertEquals(List.of(), exposedFields(validator),
                        "GameDataValidator must not expose public or protected fields"),
                () -> assertEquals(List.of(), mutableStaticFields,
                        "GameDataValidator must not hold mutable static fields"),
                () -> assertEquals(List.of("main", "validate"), declaredPublicMethods(validator),
                        "GameDataValidator must expose only main and validate as public methods"),
                () -> assertEquals(List.of(), declaredProtectedMethods(validator),
                        "GameDataValidator must not declare protected methods"),
                () -> assertEquals(List.of("MissingShipImage", "ValidationReport"), exposedNestedTypes(validator),
                        "GameDataValidator must expose only MissingShipImage and ValidationReport publicly"),
                () -> assertTrue(Modifier.isPublic(mainMethod.getModifiers())
                                && Modifier.isStatic(mainMethod.getModifiers())
                                && mainMethod.getReturnType() == void.class,
                        "GameDataValidator.main(String[]) must remain public static void"),
                () -> assertTrue(Modifier.isPublic(validateMethod.getModifiers())
                                && Modifier.isStatic(validateMethod.getModifiers())
                                && validateMethod.getReturnType() == validationReport,
                        "GameDataValidator.validate(GameData, Path) must remain public static ValidationReport"),
                () -> assertTrue(Modifier.isPublic(missingShipImage.getModifiers())
                                && Modifier.isFinal(missingShipImage.getModifiers())
                                && missingShipImage.isRecord(),
                        "MissingShipImage must remain a public final record"),
                () -> assertTrue(Modifier.isPublic(validationReport.getModifiers())
                                && Modifier.isFinal(validationReport.getModifiers())
                                && validationReport.isRecord(),
                        "ValidationReport must remain a public final record"),
                () -> assertTrue(Modifier.isPublic(hasFindingsMethod.getModifiers())
                                && !Modifier.isStatic(hasFindingsMethod.getModifiers())
                                && hasFindingsMethod.getReturnType() == boolean.class,
                        "ValidationReport.hasFindings() must remain a public instance boolean method"),
                () -> assertPackagePrivateNestedType(nestedTypes, "BootstrapProvider"),
                () -> assertPackagePrivateNestedType(nestedTypes, "DirectoryProbe"),
                () -> assertNoImport(validatorSource, "com.kor.admiralty.ui"),
                () -> assertNoImport(validatorSource, "javax.swing"),
                () -> assertNoImport(validatorSource, "java.awt"),
                () -> assertNoImport(validatorSource, "com.kor.admiralty.AppSession"),
                () -> assertNoImport(validatorSource, "com.kor.admiralty.io.AdmiralsStore"),
                () -> assertNoImport(validatorSource, "com.kor.admiralty.ui.artwork.ShipArtwork"),
                () -> assertNoImport(validatorSource, "com.kor.admiralty.io.GameDataRefresh"),
                () -> assertNoTypeReference(validatorSource, "AppSession"),
                () -> assertNoTypeReference(validatorSource, "AdmiralsStore"),
                () -> assertNoTypeReference(validatorSource, "ShipArtwork"),
                () -> assertNoTypeReference(validatorSource, "GameDataRefresh"));
    }

    /**
     * Lexical regions relevant to excluding non-code text from simple source
     * dependency discovery.
     */
    private enum JavaSourceRegion {
        CODE,
        LINE_COMMENT,
        BLOCK_COMMENT,
        STRING,
        CHARACTER,
        TEXT_BLOCK
    }
}
