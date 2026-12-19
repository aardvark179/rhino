/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

import java.util.Arrays;

/**
 * The property names of an object literal, which lets a call site fill each new object directly
 * with the shape the first one ended up with, instead of adding its properties one at a time. Only
 * literals whose properties are all plain values with distinct names, which are not array indexes
 * or special properties, are described by this class.
 *
 * <p>The names are given as a comma separated string.
 *
 * <p>This class is an internal API used by compiled code and may change without notice.
 */
public final class ObjectLiteralShape {
    private final Object[] names;
    private volatile Shape shape;

    private static final class Shape {
        final CompactDescriptorMap<?, ?> descriptors;
        final int[] offsets;

        Shape(CompactDescriptorMap<?, ?> descriptors, int[] offsets) {
            this.descriptors = descriptors;
            this.offsets = offsets;
        }
    }

    public ObjectLiteralShape(String names) {
        String[] split = names.split(",", -1);
        this.names = new Object[split.length];
        for (int i = 0; i < split.length; i++) {
            this.names[i] = split[i].intern();
        }
    }

    /** Fill obj, a newly created object, with the literal's property values. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void fill(
            ObjectLiteralShape literal, Object obj, Object[] values, Context cx, VarScope scope) {
        var shape = literal.shape;
        if (shape != null && obj.getClass() == NativeObject.class) {
            var so = (NativeObject) obj;
            var map = so.getMap();
            if (CompactSlotMap.isPlainOrEmpty(map) && map.isEmpty()) {
                if (shape.offsets.length == 1) {
                    so.setMap(
                            new SingleEntryCompactSlotMap<>(
                                    (CompactDescriptorMap) shape.descriptors,
                                    so,
                                    values[0],
                                    null,
                                    null));
                    return;
                }
                var newValues = new Object[shape.descriptors.getStorageSize()];
                for (int i = 0; i < shape.offsets.length; i++) {
                    newValues[shape.offsets[i]] = values[i];
                }
                so.setMap(
                        CompactSlotMap.create(
                                (CompactDescriptorMap) shape.descriptors, so, newValues, false));
                return;
            }
        }
        ScriptRuntime.fillObjectLiteral((Scriptable) obj, literal.names, values, null, cx, scope);
        if (shape == null && obj.getClass() == NativeObject.class) {
            literal.shape = shapeOf((NativeObject) obj, literal.names);
        }
    }

    /** The shape of an object holding only the literal's properties, or null if not shareable. */
    private static Shape shapeOf(NativeObject obj, Object[] names) {
        var map = obj.getMap();
        if (!CompactSlotMap.isPlain(map)) {
            return null;
        }
        var descriptors = ((CompactSlotMap<?, ?>) map).getDescriptors();
        if (descriptors.isPrivate() || descriptors.size() != names.length) {
            return null;
        }
        var offsets = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            var holder = descriptors.query(names[i], 0);
            if (holder == null
                    || !holder.getDescriptor().isPlainValue()
                    || holder.getDescriptor().getAttributes() != ScriptableObject.EMPTY) {
                return null;
            }
            offsets[i] = holder.getOffset();
        }
        return new Shape(descriptors, offsets);
    }

    @Override
    public String toString() {
        return "ObjectLiteralShape" + Arrays.toString(names);
    }
}
