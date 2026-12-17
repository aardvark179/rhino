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

    private ContextTemplate(ContextConfig config) {
        this.config = config;
    }

    static ContextTemplate forConfig(ContextConfig config) {
        return CACHE.computeIfAbsent(config, ContextTemplate::new);
    }

    public ContextConfig getConfig() {
        return config;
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
