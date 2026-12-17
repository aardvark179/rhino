/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The cached, immutable result of a {@link ContextBuilder}. Instances are obtained through {@link
 * ContextBuilder#build()}, and one is shared by every equal {@link ContextConfig}.
 */
public final class ContextTemplate {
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
        return config.isSafe()
                ? ScriptRuntime.initSafeStandardObjects(cx, config, scope, sealed)
                : ScriptRuntime.initStandardObjects(cx, config, scope, sealed);
    }
}
