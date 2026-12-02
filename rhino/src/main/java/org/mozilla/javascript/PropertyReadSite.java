/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

/**
 * A property read made repeatedly by the runtime, such as of an iterator result's "done" and
 * "value" properties, which caches the property's location like a compiled call site does. The
 * cache is created on the second read, so reads made only once cost nothing extra, and is replaced
 * a limited number of times before the site falls back to generic lookups for good.
 */
final class PropertyReadSite {
    private static final int MAX_CACHES = 4;

    private final String name;
    private PropertyCache cache;
    private int reads;

    PropertyReadSite(String name) {
        this.name = name;
    }

    /** Read the property as {@link ScriptableObject#getProperty(Scriptable, String)} does. */
    Object get(Scriptable obj) {
        var c = cache;
        if (c != null && PropertyCache.test(c, obj)) {
            var value = PropertyCache.cachedValue(c, obj);
            if (value != Scriptable.NOT_FOUND) {
                return value;
            }
        } else if (reads > 0 && reads <= MAX_CACHES) {
            cache = PropertyCache.create(obj, name);
        }
        if (reads <= MAX_CACHES) {
            reads++;
        }
        return ScriptableObject.getProperty(obj, name);
    }
}
