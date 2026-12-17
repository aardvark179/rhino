/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

/**
 * An {@link Initializable} that takes its configuration from an {@link InitContext} rather than
 * from the current {@link Context}.
 */
@FunctionalInterface
public interface ConfigAwareInitializable extends Initializable {
    Object initialize(InitContext ic, VarScope scope);

    /** Adapts an initializer which does not read the configuration. */
    static ConfigAwareInitializable of(Initializable initializer) {
        return (ic, scope) -> initializer.initialize(ic.getContext(), scope, ic.isSealed());
    }

    @Override
    default Object initialize(Context cx, VarScope scope, boolean sealed) {
        return initialize(InitContext.forContext(cx, sealed), scope);
    }
}
