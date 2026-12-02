/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

/**
 * Element reads and writes which compiled code links for {@link NativeArray} receivers. Elements
 * held in an array's dense storage are accessed directly, and anything else takes the generic path.
 *
 * <p>This class is an internal API used by compiled code and may change without notice.
 */
public final class DenseArrayAccess {
    private DenseArrayAccess() {}

    /** Whether obj is exactly a {@link NativeArray}, whose element access this class handles. */
    public static boolean test(Object obj) {
        return obj != null && obj.getClass() == NativeArray.class;
    }

    public static Object getIndex(Object obj, double index, Context cx, VarScope scope) {
        int i = (int) index;
        if (i == index) {
            var value = ((NativeArray) obj).getDenseElement(i);
            if (value != Scriptable.NOT_FOUND) {
                return value;
            }
        }
        return ScriptRuntime.getObjectIndex(obj, index, cx, scope);
    }

    public static Object getElement(Object obj, Object elem, Context cx, VarScope scope) {
        if (elem instanceof Integer) {
            var value = ((NativeArray) obj).getDenseElement((Integer) elem);
            if (value != Scriptable.NOT_FOUND) {
                return value;
            }
        } else if (elem instanceof Double) {
            double d = (Double) elem;
            int i = (int) d;
            if (i == d) {
                var value = ((NativeArray) obj).getDenseElement(i);
                if (value != Scriptable.NOT_FOUND) {
                    return value;
                }
            }
        }
        return ScriptRuntime.getObjectElem(obj, elem, cx, scope);
    }

    public static Object setIndex(
            Object obj, double index, Object value, Context cx, VarScope scope) {
        int i = (int) index;
        if (i == index && ((NativeArray) obj).setDenseElement(i, value)) {
            return value;
        }
        return ScriptRuntime.setObjectIndex(obj, index, value, cx, scope);
    }

    public static Object setElement(
            Object obj, Object elem, Object value, Context cx, VarScope scope) {
        if (elem instanceof Integer) {
            if (((NativeArray) obj).setDenseElement((Integer) elem, value)) {
                return value;
            }
        } else if (elem instanceof Double) {
            double d = (Double) elem;
            int i = (int) d;
            if (i == d && ((NativeArray) obj).setDenseElement(i, value)) {
                return value;
            }
        }
        return ScriptRuntime.setObjectElem(obj, elem, value, cx, scope);
    }
}
