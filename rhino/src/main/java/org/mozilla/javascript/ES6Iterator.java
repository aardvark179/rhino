/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

import static org.mozilla.javascript.ClassDescriptor.Builder.value;
import static org.mozilla.javascript.ClassDescriptor.Destination.CTOR;

import java.io.Serial;

public abstract class ES6Iterator extends ScriptableObject {

    @Serial private static final long serialVersionUID = 2438373029140003950L;

    public static final String NEXT_METHOD = "next";
    public static final String DONE_PROPERTY = "done";
    public static final String RETURN_PROPERTY = "return";
    public static final String VALUE_PROPERTY = "value";
    public static final String RETURN_METHOD = "return";

    public static ClassDescriptor makeDescriptor(String tag) {
        return new ClassDescriptor.Builder<ES6Iterator>(tag)
                .withMethod(CTOR, "next", 0, ES6Iterator::js_next)
                .withProp(CTOR, SymbolKey.TO_STRING_TAG, value(tag, DONTENUM | READONLY))
                .build();
    }

    public static ClassSpec<ES6Iterator> makeSpec(String tag) {
        return new ClassDescriptor.Builder<ES6Iterator>(tag)
                .withMethod(CTOR, "next", 0, ES6Iterator::js_next)
                .withProp(CTOR, SymbolKey.TO_STRING_TAG, value(tag, DONTENUM | READONLY))
                .buildSpec();
    }

    public static ScriptableObject initialize(
            InitContext ic, ClassSpec<ES6Iterator> spec, TopLevel scope, ScriptableObject obj) {
        var proto = ic.resolve(spec).populateGlobal(ic, scope, obj);
        var iteratorPrototype = NativeES2025Iterator.getIteratorPrototype(scope);
        if (iteratorPrototype != null) {
            proto.setPrototype(iteratorPrototype);
        }
        return proto;
    }

    public static ScriptableObject initialize(
            ClassDescriptor desc,
            Context cx,
            TopLevel scope,
            ScriptableObject obj,
            boolean sealed) {
        var proto = desc.populateGlobal(cx, scope, obj, sealed);
        var iteratorPrototype = NativeES2025Iterator.getIteratorPrototype(scope);
        if (iteratorPrototype != null) {
            proto.setPrototype(iteratorPrototype);
        }
        return proto;
    }

    /**
     * Define the prototype of an iterator type so that it is only built by {@code init} when it is
     * first used. {@code init} should return the result of {@link #initialize(ClassDescriptor,
     * Context, TopLevel, ScriptableObject, boolean)}.
     */
    public static void defineLazily(
            TopLevel scope, TopLevel.Intrinsics type, boolean sealed, Initializable init) {
        scope.defineUnboundIntrinsic(type, sealed, init);
    }

    /** As above, but the initializer will see the configuration of {@code ic}. */
    public static void defineLazily(
            InitContext ic,
            TopLevel scope,
            TopLevel.Intrinsics type,
            ConfigAwareInitializable init) {
        scope.defineUnboundIntrinsic(ic, type, init);
    }

    protected boolean exhausted = false;
    private String tag;

    protected ES6Iterator() {}

    protected ES6Iterator(VarScope scope, String tag, TopLevel.Intrinsics prototype) {
        this.tag = tag;
        TopLevel top = ScriptableObject.getTopLevelScope(scope);
        this.setParentScope(top);
        setPrototype((Scriptable) TopLevel.getIntrinsic(top, prototype));
    }

    private static ES6Iterator realThis(Object thisObj) {
        return LambdaConstructor.convertThisObject(thisObj, ES6Iterator.class);
    }

    private static Object js_next(
            Context cx, JSFunction f, Object nt, VarScope s, Object thisObj, Object[] args) {
        ES6Iterator iterator = realThis(thisObj);
        return iterator.next(cx, s);
    }

    protected abstract boolean isDone(Context cx, VarScope scope);

    protected abstract Object nextValue(Context cx, VarScope scope);

    protected Object next(Context cx, VarScope scope) {
        Object value = Undefined.instance;
        boolean done = isDone(cx, scope) || this.exhausted;
        if (!done) {
            value = nextValue(cx, scope);
        } else {
            this.exhausted = true;
        }
        return makeIteratorResult(cx, scope, Boolean.valueOf(done), value);
    }

    protected String getTag() {
        return tag;
    }

    // 25.1.1.3 The IteratorResult Interface
    static Scriptable makeIteratorResult(Context cx, VarScope scope, Boolean done) {
        return makeIteratorResult(cx, scope, done, Undefined.instance);
    }

    static Scriptable makeIteratorResult(Context cx, VarScope scope, Boolean done, Object value) {
        final Scriptable iteratorResult = cx.newObject(scope);
        ScriptableObject.putProperty(iteratorResult, VALUE_PROPERTY, value);
        ScriptableObject.putProperty(iteratorResult, DONE_PROPERTY, done);
        return iteratorResult;
    }
}
