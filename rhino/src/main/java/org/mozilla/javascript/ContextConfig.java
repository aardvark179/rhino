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
import java.util.Objects;

/**
 * An immutable snapshot of everything that determines which standard objects are created by {@link
 * ContextTemplate#initStandardObjects}, and so the key under which templates are cached.
 */
public final class ContextConfig implements Serializable {
    @Serial private static final long serialVersionUID = 1L;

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
