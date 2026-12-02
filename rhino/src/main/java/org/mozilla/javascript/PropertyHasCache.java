/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

/**
 * Whether an object or its prototype chain has a property, which lets a call site answer the {@code
 * in} operator without hash lookups while the object and its prototypes have the same shapes. A
 * property which is found is found in the same object while the shapes on the way to it are the
 * same, and a property which is not found is not found while the whole prototype chain has the same
 * shapes and still ends in the same place. Only objects of classes which do not override any of the
 * property access methods of {@link Scriptable} are cached.
 *
 * <p>This class is an internal API used by compiled code and may change without notice.
 */
public final class PropertyHasCache {
    private final Class<?> objClass;
    private final CompactDescriptorMap<?, ?>[] shapes;
    private final WeakReference<?>[] protos;
    private final boolean found;

    private PropertyHasCache(
            Class<?> objClass,
            ArrayList<CompactDescriptorMap<?, ?>> shapes,
            ArrayList<WeakReference<?>> protos,
            boolean found) {
        this.objClass = objClass;
        this.shapes = shapes.toArray(new CompactDescriptorMap<?, ?>[0]);
        this.protos = protos.toArray(new WeakReference<?>[0]);
        this.found = found;
    }

    /**
     * Create a cache for whether obj has the property name, which is not an array index, or return
     * null if the lookup passes through objects whose lookup cannot be cached.
     */
    public static PropertyHasCache create(Object obj, String name) {
        if (!(obj instanceof ScriptableObject)) {
            return null;
        }
        var shapes = new ArrayList<CompactDescriptorMap<?, ?>>();
        var protos = new ArrayList<WeakReference<?>>();
        protos.add(null);
        Scriptable o = (Scriptable) obj;
        while (true) {
            if (!PropertyCache.CACHEABLE.get(o.getClass())) {
                return null;
            }
            var shape = NameCache.shapeOf(o);
            if (shape == null) {
                return null;
            }
            shapes.add(shape);
            if (shape.query(name, 0) != null) {
                return new PropertyHasCache(obj.getClass(), shapes, protos, true);
            }
            o = o.getPrototype();
            if (o == null) {
                return new PropertyHasCache(obj.getClass(), shapes, protos, false);
            }
            protos.add(new WeakReference<>(o));
        }
    }

    /** Whether obj, and the prototypes the property is looked up in, have the cached shapes. */
    public static boolean test(PropertyHasCache cache, Object obj) {
        if (obj == null
                || obj.getClass() != cache.objClass
                || NameCache.shapeOf(obj) != cache.shapes[0]) {
            return false;
        }
        Scriptable o = (Scriptable) obj;
        for (int i = 1; i < cache.shapes.length; i++) {
            var proto = o.getPrototype();
            if (proto == null
                    || proto != cache.protos[i].get()
                    || NameCache.shapeOf(proto) != cache.shapes[i]) {
                return false;
            }
            o = proto;
        }
        return cache.found || o.getPrototype() == null;
    }

    /** Whether the property was found when the cache was created. */
    public boolean isFound() {
        return found;
    }

    /** The number of prototypes checked by the cache, for debugging. */
    public int getPrototypeDepth() {
        return shapes.length - 1;
    }
}
