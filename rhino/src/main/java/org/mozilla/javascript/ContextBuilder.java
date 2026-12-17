/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

/**
 * Collects the configuration that affects standard object initialization and turns it into a
 * cached, immutable {@link ContextTemplate}.
 */
public final class ContextBuilder {
    private int languageVersion = Context.VERSION_DEFAULT;
    private int features;
    private boolean safe;
    private Class<? extends RegExpProxy> regExpProxyClass;

    public ContextBuilder() {}

    /**
     * Takes a snapshot of the settings of {@code cx} that affect initialization, including the
     * results of {@link Context#hasFeature(int)}.
     */
    public static ContextBuilder from(Context cx, boolean safe) {
        var builder = new ContextBuilder().languageVersion(cx.getLanguageVersion()).safe(safe);
        for (int feature : ContextConfig.trackedFeatures()) {
            builder.feature(feature, cx.hasFeature(feature));
        }
        RegExpProxy proxy = ScriptRuntime.getRegExpProxy(cx);
        builder.regExpProxyClass = proxy == null ? null : proxy.getClass();
        return builder;
    }

    public ContextBuilder languageVersion(int version) {
        this.languageVersion = version;
        return this;
    }

    /**
     * Sets a feature. Only {@link Context#FEATURE_E4X}, {@link Context#FEATURE_V8_EXTENSIONS} and
     * {@link Context#FEATURE_THREAD_SAFE_OBJECTS} affect initialization, and others are rejected.
     */
    public ContextBuilder feature(int feature, boolean value) {
        int bit = ContextConfig.featureBit(feature);
        features = value ? (features | bit) : (features & ~bit);
        return this;
    }

    /** Selects {@code initSafeStandardObjects} rather than {@code initStandardObjects}. */
    public ContextBuilder safe(boolean safe) {
        this.safe = safe;
        return this;
    }

    public ContextBuilder regExpProxyClass(Class<? extends RegExpProxy> regExpProxyClass) {
        this.regExpProxyClass = regExpProxyClass;
        return this;
    }

    public ContextConfig config() {
        return new ContextConfig(languageVersion, features, safe, regExpProxyClass);
    }

    /** Returns the template for this configuration; equal configurations share one template. */
    public ContextTemplate build() {
        return ContextTemplate.forConfig(config());
    }
}
