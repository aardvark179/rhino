/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

import java.io.Serial;
import org.mozilla.javascript.typedarrays.NativeTypedArrayView;

public final class NativeArrayIterator extends ES6Iterator {
    public enum ARRAY_ITERATOR_TYPE {
        ENTRIES,
        KEYS,
        VALUES
    }

    @Serial private static final long serialVersionUID = 3370645355934941865L;
    private static final String ITERATOR_TAG = "ArrayIterator";

    private static final ClassDescriptor DESCRIPTOR = ES6Iterator.makeDescriptor("Array Iterator");

    private ARRAY_ITERATOR_TYPE type;

    static void init(Context cx, TopLevel scope, boolean sealed) {
        ES6Iterator.defineLazily(
                scope,
                TopLevel.Intrinsics.ArrayIteratorPrototype,
                sealed,
                (lcx, lscope, lsealed) ->
                        ES6Iterator.initialize(
                                DESCRIPTOR,
                                lcx,
                                (TopLevel) lscope,
                                new NativeArrayIterator(),
                                lsealed));
    }

    /** Only for constructing the prototype object. */
    private NativeArrayIterator() {
        super();
    }

    public NativeArrayIterator(VarScope scope, Object arrayLike, ARRAY_ITERATOR_TYPE type) {
        super(scope, ITERATOR_TAG, TopLevel.Intrinsics.ArrayIteratorPrototype);
        this.index = 0;
        this.arrayLike = (Scriptable) arrayLike;
        this.type = type;
    }

    @Override
    public String getClassName() {
        return "Array Iterator";
    }

    @Override
    protected boolean isDone(Context cx, VarScope scope) {
        if (arrayLike instanceof NativeTypedArrayView) {
            NativeTypedArrayView<?> typedArray = (NativeTypedArrayView<?>) arrayLike;
            if (typedArray.isTypedArrayOutOfBounds()) {
                throw ScriptRuntime.typeErrorById("msg.typed.array.out.of.bounds");
            }
        }
        return index >= NativeArray.getLengthProperty(cx, arrayLike);
    }

    @Override
    protected Object nextValue(Context cx, VarScope scope) {
        int currentIndex = index++;
        if (type == ARRAY_ITERATOR_TYPE.KEYS) {
            return Integer.valueOf(currentIndex);
        }

        Object value = ScriptableObject.getProperty(arrayLike, currentIndex);
        if (value == Scriptable.NOT_FOUND) {
            value = Undefined.instance;
        }

        if (type == ARRAY_ITERATOR_TYPE.ENTRIES) {
            value = cx.newArray(scope, new Object[] {Integer.valueOf(currentIndex), value});
        }

        return value;
    }

    @Override
    protected String getTag() {
        return ITERATOR_TAG;
    }

    private Scriptable arrayLike;
    private int index;
}
