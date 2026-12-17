/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Every member a built-in class can have, each with the language version from which it exists. It
 * is independent of any configuration, and is held in a static field of the class it describes.
 * {@link ContextTemplate#resolve(ClassSpec)} turns it into the {@link ClassDescriptor} for one
 * configuration.
 *
 * <p>Create one with {@link ClassDescriptor.Builder#buildSpec()}.
 */
public final class ClassSpec<T extends ScriptableObject> {
    private static final AtomicInteger NEXT_ID = new AtomicInteger();

    private final int id = NEXT_ID.getAndIncrement();
    private final JSDescriptor<JSFunction> ctorDesc;
    private final int protoAttrs;
    private final ClassDescriptor.Props<JSFunction> ctorProps;
    private final ClassDescriptor.Props<T> protoProps;
    private final ClassDescriptor<T> all;

    ClassSpec(
            JSDescriptor<JSFunction> ctorDesc,
            int protoAttrs,
            ClassDescriptor.Props<JSFunction> ctorProps,
            ClassDescriptor.Props<T> protoProps) {
        this.ctorDesc = ctorDesc;
        this.protoAttrs = protoAttrs;
        this.ctorProps = ctorProps;
        this.protoProps = protoProps;
        this.all = ClassDescriptor.create(ctorDesc, protoAttrs, ctorProps, protoProps);
    }

    /** A number that is unique to this spec, used by templates to index what they resolved. */
    int id() {
        return id;
    }

    static int count() {
        return NEXT_ID.get();
    }

    /** The descriptor for {@code config}, with only the members which apply to it. */
    ClassDescriptor<T> resolve(ContextConfig config) {
        int version = config.getLanguageVersion();
        return ClassDescriptor.create(
                ctorDesc,
                protoAttrs,
                ctorProps.forVersion(version),
                protoProps.forVersion(version));
    }

    public JSDescriptor<JSFunction> ctorDesc() {
        return ctorDesc;
    }

    /** Finds the descriptor of a prototype method, whichever version it applies from. */
    public JSDescriptor<JSFunction> findProtoDesc(Object name) {
        return all.findProtoDesc(name);
    }

    /** Finds the descriptor of a constructor method, whichever version it applies from. */
    public JSDescriptor<JSFunction> findCtorDesc(Object name) {
        return all.findCtorDesc(name);
    }
}
