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

    /**
     * Initializes the standard objects in {@code scope}, or in a new {@link TopLevel} if it is
     * null.
     */
    public TopLevel initStandardObjects(Context cx, TopLevel scope, boolean sealed) {
        var ic = new InitContext(cx, this, sealed);
        return config.isSafe()
                ? ScriptRuntime.initSafeStandardObjects(ic, scope)
                : ScriptRuntime.initStandardObjects(ic, scope);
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
