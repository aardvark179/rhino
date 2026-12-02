/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

/**
 * The location of a let or const binding in the scope declaring it, which lets a call site
 * initialize the binding without a hash lookup while the scope has the same shape. Only scopes
 * which hold their bindings in their own slot map, and initialize them as {@link ScopeObject} does,
 * are cached.
 *
 * <p>This class is an internal API used by compiled code and may change without notice.
 */
public final class BindingInitCache {
    private final Class<?> scopeClass;
    private final CompactDescriptorMap<?, ?> shape;
    private final int offset;
    private final boolean readOnly;

    private BindingInitCache(
            Class<?> scopeClass, CompactDescriptorMap<?, ?> shape, DescriptorHolder<?, ?> holder) {
        this.scopeClass = scopeClass;
        this.shape = shape;
        this.offset = holder.getOffset();
        this.readOnly = (holder.getDescriptor().getAttributes() & ScriptableObject.READONLY) != 0;
    }

    /**
     * Create a cache for initializing name in the scope bound to it, or return null if the scope
     * does not hold the binding as a plain value in a slot map whose values may be written
     * directly.
     */
    public static BindingInitCache create(Object bound, String name) {
        if (bound == null || !CACHEABLE.get(bound.getClass())) {
            return null;
        }
        var shape = writableShapeOf(bound);
        if (shape == null) {
            return null;
        }
        var holder = shape.query(name, 0);
        if (holder == null || !holder.getDescriptor().isPlainValue()) {
            return null;
        }
        return new BindingInitCache(bound.getClass(), shape, holder);
    }

    /** Whether bound still has the cached shape. */
    public static boolean test(BindingInitCache cache, VarScope bound) {
        return bound != null
                && bound.getClass() == cache.scopeClass
                && writableShapeOf(bound) == cache.shape;
    }

    /**
     * Initialize the binding in a scope which has passed {@link #test}, as {@link
     * ScopeObject#initializeBinding} does: a const which is already initialized keeps its value.
     */
    public static Object init(BindingInitCache cache, VarScope bound, Object value, Context cx) {
        var values = ((CompactSlotMap<?, ?>) ((ScopeObject) bound).getMap()).getValues();
        if (!cache.readOnly || values[cache.offset] == VarScope.UNINITIALIZED) {
            values[cache.offset] = value;
        }
        return value;
    }

    private static CompactDescriptorMap<?, ?> writableShapeOf(Object obj) {
        if (obj instanceof SlotMapOwner<?> owner
                && owner.getMap().getClass() == CompactSlotMap.class) {
            var descriptors = ((CompactSlotMap<?, ?>) owner.getMap()).getDescriptors();
            return descriptors.isPrivate() ? null : descriptors;
        }
        return null;
    }

    private static final ClassValue<Boolean> CACHEABLE =
            new ClassValue<>() {
                @Override
                protected Boolean computeValue(Class<?> c) {
                    return NameCache.SCOPE_CACHEABLE.get(c)
                            && NameSetCache.declarer(
                                            c, "initializeBinding", String.class, Object.class)
                                    == ScopeObject.class;
                }
            };
}
