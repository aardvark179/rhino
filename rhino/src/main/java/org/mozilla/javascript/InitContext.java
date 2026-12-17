/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

/**
 * What a built-in needs to know while it is being initialized: the {@link Context} doing the work,
 * the {@link ContextTemplate} the scope is being built from, and whether the objects are sealed.
 * Initializers should read configuration from {@link #getConfig()} and not from the {@code
 * Context}, so that lazily loaded built-ins agree with the scope they belong to.
 */
public final class InitContext {
    private final Context cx;
    private final ContextTemplate template;
    private final boolean sealed;

    public InitContext(Context cx, ContextTemplate template, boolean sealed) {
        this.cx = cx;
        this.template = template;
        this.sealed = sealed;
    }

    /** For callers that only have a {@link Context}; the template is derived from it. */
    public static InitContext forContext(Context cx, boolean sealed) {
        return new InitContext(cx, ContextBuilder.from(cx, false).build(), sealed);
    }

    public Context getContext() {
        return cx;
    }

    public ContextTemplate getTemplate() {
        return template;
    }

    public ContextConfig getConfig() {
        return template.getConfig();
    }

    public boolean isSealed() {
        return sealed;
    }

    public int getLanguageVersion() {
        return template.getConfig().getLanguageVersion();
    }

    public boolean hasFeature(int feature) {
        return template.getConfig().hasFeature(feature);
    }

    /** The descriptor for {@code spec} in this context's configuration. */
    public <T extends ScriptableObject> ClassDescriptor<T> resolve(ClassSpec<T> spec) {
        return template.resolve(spec);
    }

    Object run(Initializable initializer, VarScope scope) {
        if (initializer instanceof ConfigAwareInitializable) {
            return ((ConfigAwareInitializable) initializer).initialize(this, scope);
        }
        return initializer.initialize(cx, scope, sealed);
    }

    /**
     * Builds the context for a lazy initializer. A null {@code template} means the initializer was
     * registered without one, and so follows the current {@code Context}.
     */
    static InitContext forLazy(
            Initializable initializer, ContextTemplate template, boolean sealed) {
        Context cx = Context.getCurrentContext();
        if (template == null && initializer instanceof ConfigAwareInitializable && cx != null) {
            template = ContextBuilder.from(cx, false).build();
        }
        return new InitContext(cx, template, sealed);
    }
}
