/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

import java.util.Arrays;

/**
 * The let and const bindings a block scope declares, which lets a call site entering the block
 * create each new scope directly with the shape the first one ended up with, instead of adding its
 * bindings one at a time. Every scope created by the site then shares that shape, so name lookups
 * through them can be cached.
 *
 * <p>The bindings are described by a string of comma separated entries, each a kind character
 * followed by the binding's name: {@code L} for a let, {@code C} for a const in ES6 code, and
 * {@code K} for a legacy const.
 *
 * <p>This class is an internal API used by compiled code and may change without notice.
 */
public final class BlockScopeShape {
    private final String[] names;
    private final char[] kinds;
    private volatile Shape shape;

    private static final class Shape {
        final CompactDescriptorMap<?, ?> descriptors;
        final int[] offsets;

        Shape(CompactDescriptorMap<?, ?> descriptors, int[] offsets) {
            this.descriptors = descriptors;
            this.offsets = offsets;
        }
    }

    public BlockScopeShape(String bindings) {
        String[] entries = bindings.split(",", -1);
        names = new String[entries.length];
        kinds = new char[entries.length];
        for (int i = 0; i < entries.length; i++) {
            kinds[i] = entries[i].charAt(0);
            names[i] = entries[i].substring(1).intern();
        }
    }

    /** Create the scope for entering the block, with parent as its parent scope. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static VarScope enter(BlockScopeShape blockShape, VarScope parent) {
        var scope = new LocalScope(parent);
        var shape = blockShape.shape;
        if (shape != null) {
            if (shape.offsets.length == 1) {
                scope.setMap(
                        new SingleEntryCompactSlotMap<>(
                                (CompactDescriptorMap) shape.descriptors,
                                scope,
                                VarScope.UNINITIALIZED,
                                null,
                                null));
                return scope;
            }
            var values = new Object[shape.descriptors.getStorageSize()];
            for (int offset : shape.offsets) {
                values[offset] = VarScope.UNINITIALIZED;
            }
            scope.setMap(
                    CompactSlotMap.create(
                            (CompactDescriptorMap) shape.descriptors, scope, values, false));
            return scope;
        }
        for (int i = 0; i < blockShape.names.length; i++) {
            switch (blockShape.kinds[i]) {
                case 'L':
                    scope.createMutableBinding(blockShape.names[i], false);
                    break;
                case 'C':
                    scope.createImmutableBinding(blockShape.names[i], true);
                    break;
                default:
                    scope.createImmutableBinding(blockShape.names[i], false);
                    break;
            }
        }
        blockShape.shape = shapeOf(scope, blockShape.names);
        return scope;
    }

    /**
     * The shape a scope holding only the uninitialized bindings has, or null if it cannot be
     * shared.
     */
    private static Shape shapeOf(LocalScope scope, String[] names) {
        var map = scope.getMap();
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
            if (holder == null || !holder.getDescriptor().isPlainValue()) {
                return null;
            }
            offsets[i] = holder.getOffset();
        }
        return new Shape(descriptors, offsets);
    }

    @Override
    public String toString() {
        return "BlockScopeShape" + Arrays.toString(names);
    }
}
