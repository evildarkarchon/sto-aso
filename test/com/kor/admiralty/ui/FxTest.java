/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a JUnit 5 test class or method as requiring OpenJFX 27 Headless Glass.
 * Combines {@code @Tag("fx")} (enabling {@code -DincludeTags=fx} and
 * {@code -DexcludeTags=fx} filtering) with {@link FxToolkitExtension}.
 */
@Documented
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Tag("fx")
@ExtendWith(FxToolkitExtension.class)
public @interface FxTest {
}
