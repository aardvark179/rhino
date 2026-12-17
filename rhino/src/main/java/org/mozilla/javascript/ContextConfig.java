/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

import java.util.Objects;

/**
 * An immutable snapshot of everything that determines which standard objects are created by {@link
 * ContextTemplate#initStandardObjects}, and so the key under which templates are cached.
 */
public final class ContextConfig {
    private static final int[] FEATURES = {
        Context.FEATURE_E4X, Context.FEATURE_V8_EXTENSIONS, Context.FEATURE_THREAD_SAFE_OBJECTS
    };

    private final int languageVersion;
    private final int features;
    private final boolean safe;
    private final Class<? extends RegExpProxy> regExpProxyClass;

    ContextConfig(
            int languageVersion,
            int features,
            boolean safe,
            Class<? extends RegExpProxy> regExpProxyClass) {
        this.languageVersion = languageVersion;
        this.features = features;
        this.safe = safe;
        this.regExpProxyClass = regExpProxyClass;
    }

    static int featureBit(int feature) {
        for (int i = 0; i < FEATURES.length; i++) {
            if (FEATURES[i] == feature) {
                return 1 << i;
            }
        }
        throw new IllegalArgumentException("Feature does not affect initialization: " + feature);
    }

    static int[] trackedFeatures() {
        return FEATURES;
    }

    public int getLanguageVersion() {
        return languageVersion;
    }

    public boolean hasFeature(int feature) {
        return (features & featureBit(feature)) != 0;
    }

    public boolean isSafe() {
        return safe;
    }

    public Class<? extends RegExpProxy> getRegExpProxyClass() {
        return regExpProxyClass;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ContextConfig)) {
            return false;
        }
        ContextConfig other = (ContextConfig) o;
        return languageVersion == other.languageVersion
                && features == other.features
                && safe == other.safe
                && regExpProxyClass == other.regExpProxyClass;
    }

    @Override
    public int hashCode() {
        return Objects.hash(languageVersion, features, safe, regExpProxyClass);
    }
}
