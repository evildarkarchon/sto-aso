/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * <p>
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty.beans;

import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Shared package-private assertions and state helpers for {@link Admiral}
 * domain tests.
 */
final class AdmiralTestSupport {

    private AdmiralTestSupport() {
    }

    /**
     * Sets an Admiral's {@code planningRevision} directly so overflow
     * prevalidation tests can exercise the {@code Long.MAX_VALUE} boundary.
     *
     * @param admiral  Admiral instance to update
     * @param revision target planning revision
     * @throws ReflectiveOperationException if {@code planningRevision} cannot be updated
     */
    static void setPlanningRevision(Admiral admiral, long revision) throws ReflectiveOperationException {
        Field field = Admiral.class.getDeclaredField("planningRevision");
        field.setAccessible(true);
        field.setLong(admiral, revision);
    }

    /**
     * Asserts that a usage map delivered through {@code Admiral.PROP_USAGE}
     * rejects structural mutation.
     *
     * @param value event payload value to inspect
     * @return verified unmodifiable usage map
     */
    @SuppressWarnings("unchecked")
    static Map<String, Integer> assertUnmodifiableUsageMap(Object value) {
        Map<String, Integer> usage = assertInstanceOf(Map.class, value);
        assertThrows(UnsupportedOperationException.class, () -> usage.put("Injected Ship", 1));
        assertThrows(UnsupportedOperationException.class, usage::clear);
        if (!usage.isEmpty()) {
            String firstKey = usage.keySet().iterator().next();
            assertThrows(UnsupportedOperationException.class, () -> usage.remove(firstKey));
        }
        return usage;
    }
}
