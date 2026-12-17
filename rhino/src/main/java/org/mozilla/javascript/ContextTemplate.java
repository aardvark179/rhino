/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.io.Serializable;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The cached, immutable result of a {@link ContextBuilder}. Instances are obtained through {@link
 * ContextBuilder#build()}, and one is shared by every equal {@link ContextConfig}.
 */
public final class ContextTemplate implements Serializable {
    @Serial private static final long serialVersionUID = 1L;

    private static final ConcurrentHashMap<ContextConfig, ContextTemplate> CACHE =
            new ConcurrentHashMap<>();

    private final ContextConfig config;
    private final int functionMapVariant;
    private final boolean threadSafe;

    private transient volatile ClassDescriptor<?>[] descriptors = new ClassDescriptor<?>[0];
    private transient volatile GlobalLayout[] globalLayouts = new GlobalLayout[0];

    /** The map a global reaches from {@code base} by a run of definitions, and their offsets. */
    static final class GlobalLayout {
        final CompactDescriptorMap<?, ?> base;
        final SlotDescriptor<?, ?, ?>[] added;
        final CompactDescriptorMap target;
        final int[] offsets;
        final HashMap<Object, Integer> indexOf;

        GlobalLayout(
                CompactDescriptorMap<?, ?> base,
                SlotDescriptor<?, ?, ?>[] added,
                CompactDescriptorMap target,
                int[] offsets) {
            this.base = base;
            this.added = added;
            this.target = target;
            this.offsets = offsets;
            this.indexOf = new HashMap<>();
            for (int i = 0; i < added.length; i++) {
                indexOf.put(added[i].getName(), i);
            }
        }

        boolean matches(CompactDescriptorMap<?, ?> base, List<SlotDescriptor<?, ?, ?>> added) {
            if (this.base != base || this.added.length != added.size()) {
                return false;
            }
            for (int i = 0; i < this.added.length; i++) {
                if (!this.added[i].equals(added.get(i))) {
                    return false;
                }
            }
            return true;
        }
    }

    private static final int MAX_GLOBAL_LAYOUTS = 8;

    private ContextTemplate(ContextConfig config) {
        this.config = config;
        this.functionMapVariant =
                config.getLanguageVersion() < Context.VERSION_ES6
                        ? BaseFunction.ARGUMENTS_VARIANT
                        : BaseFunction.ARITY_VARIANT;
        this.threadSafe = config.hasFeature(Context.FEATURE_THREAD_SAFE_OBJECTS);
    }

    static ContextTemplate forConfig(ContextConfig config) {
        return CACHE.computeIfAbsent(config, ContextTemplate::new);
    }

    public ContextConfig getConfig() {
        return config;
    }

    /** Which of {@link BaseFunction#standardMaps(int)} built-in functions start with. */
    int functionMapVariant() {
        return functionMapVariant;
    }

    /** Whether objects made from this template have thread safe slot maps. */
    boolean isThreadSafe() {
        return threadSafe;
    }

    /**
     * The descriptor for {@code spec} in this configuration, resolved the first time it is used.
     */
    @SuppressWarnings("unchecked")
    <T extends ScriptableObject> ClassDescriptor<T> resolve(ClassSpec<T> spec) {
        int id = spec.id();
        var current = descriptors;
        if (id < current.length && current[id] != null) {
            return (ClassDescriptor<T>) current[id];
        }
        var resolved = spec.resolve(config);
        synchronized (this) {
            current = descriptors;
            if (id < current.length && current[id] != null) {
                return (ClassDescriptor<T>) current[id];
            }
            var next = Arrays.copyOf(current, Math.max(id + 1, ClassSpec.count()));
            next[id] = resolved;
            descriptors = next;
        }
        return resolved;
    }

    /** The layout most recently made from {@code base}, or null. */
    GlobalLayout lastGlobalLayout(CompactDescriptorMap<?, ?> base) {
        var layouts = globalLayouts;
        for (int i = layouts.length - 1; i >= 0; i--) {
            if (layouts[i].base == base) {
                return layouts[i];
            }
        }
        return null;
    }

    /** The layout which adds {@code added} to {@code base}, computed the first time it is used. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    GlobalLayout globalLayout(
            CompactDescriptorMap<?, ?> base, List<SlotDescriptor<?, ?, ?>> added) {
        for (var l : globalLayouts) {
            if (l.matches(base, added)) {
                return l;
            }
        }
        var builder = CompactDescriptorMap.Builder.startingWith((CompactDescriptorMap) base);
        for (var d : added) {
            builder.withDescriptor((SlotDescriptor) d);
        }
        var target = builder.build();
        var offsets = new int[added.size()];
        for (int i = 0; i < offsets.length; i++) {
            offsets[i] = target.query(added.get(i).getName(), 0).getOffset();
        }
        var layout =
                new GlobalLayout(
                        base, added.toArray(new SlotDescriptor<?, ?, ?>[0]), target, offsets);
        synchronized (this) {
            var current = globalLayouts;
            GlobalLayout[] next;
            if (current.length < MAX_GLOBAL_LAYOUTS) {
                next = Arrays.copyOf(current, current.length + 1);
                next[current.length] = layout;
            } else {
                next = new GlobalLayout[MAX_GLOBAL_LAYOUTS];
                System.arraycopy(current, 1, next, 0, MAX_GLOBAL_LAYOUTS - 1);
                next[MAX_GLOBAL_LAYOUTS - 1] = layout;
            }
            globalLayouts = next;
        }
        return layout;
    }

    /**
     * Initializes the standard objects in {@code scope}, or in a new {@link TopLevel} if it is
     * null.
     */
    public TopLevel initStandardObjects(Context cx, TopLevel scope, boolean sealed) {
        var ic = new InitContext(cx, this, sealed);
        if (scope == null) {
            scope = new TopLevel();
        }
        scope.startStaging(this);
        try {
            return config.isSafe()
                    ? ScriptRuntime.initSafeStandardObjects(ic, scope)
                    : ScriptRuntime.initStandardObjects(ic, scope);
        } finally {
            scope.endStaging();
        }
    }

    @Serial
    private Object readResolve() {
        return forConfig(config);
    }

    @Serial
    private void readObject(ObjectInputStream stream) throws IOException, ClassNotFoundException {
        Context.checkDeserializationEnabled();
        stream.defaultReadObject();
    }

    @Serial
    private void writeObject(ObjectOutputStream stream) throws IOException {
        Context.checkSerializationEnabled();
        stream.defaultWriteObject();
    }

    @Serial
    private void readObjectNoData() throws InvalidObjectException {
        throw new InvalidObjectException("Missing serialized Rhino object data");
    }
}
