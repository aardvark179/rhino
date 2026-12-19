/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

import java.io.IOException;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;

/**
 * The slot map of a global object while its standard objects are being defined. Definitions are
 * collected rather than applied, and are installed together, as a map the {@link ContextTemplate}
 * computes once, by {@link #flush()}. Any other use of the map flushes it first, so the global
 * always behaves as if each definition had been made straight away.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
final class GlobalStaging implements SlotMap<Scriptable> {
    private final ScriptableObject owner;
    private final CompactSlotMap base;
    private final ContextTemplate template;

    // While the definitions match the last layout made from base, they are only counted, and
    // their values kept, until one does not.
    private ContextTemplate.GlobalLayout expected;
    private Object[] expectedValues;
    private int count;

    private List<SlotDescriptor<?, ?, ?>> descriptors;
    private List<Object> values;
    private HashMap<Object, Integer> names;

    private GlobalStaging(ScriptableObject owner, CompactSlotMap base, ContextTemplate template) {
        this.owner = owner;
        this.base = base;
        this.template = template;
        this.expected = template.lastGlobalLayout(base.getDescriptors());
        if (expected != null) {
            expectedValues = new Object[expected.added.length];
        } else {
            leaveExpected();
        }
    }

    /**
     * Starts staging the definitions made on {@code global}, if its map is one a precomputed map
     * can be built from. Returns the staging map, or null.
     */
    static GlobalStaging start(ScriptableObject global, ContextTemplate template) {
        var map = global.getMap();
        if (map instanceof GlobalStaging) {
            return (GlobalStaging) map;
        }
        if (global.isSealed()
                || !(map instanceof CompactSlotMap)
                || ((CompactSlotMap) map).getDescriptors().isPrivate()) {
            return null;
        }
        var staging = new GlobalStaging(global, (CompactSlotMap) map, template);
        global.setMap(staging);
        return staging;
    }

    /** Switches from following the expected layout to recording every definition. */
    private void leaveExpected() {
        descriptors = new ArrayList<>();
        values = new ArrayList<>();
        names = new HashMap<>();
        for (int i = 0; i < count; i++) {
            names.put(expected.added[i].getName(), i);
            descriptors.add(expected.added[i]);
            values.add(expectedValues[i]);
        }
        expected = null;
        expectedValues = null;
    }

    /**
     * Adds a definition of a property which neither the global nor the definitions so far have.
     * Returns false, and does nothing, otherwise.
     */
    boolean stage(SlotDescriptor<?, ?, ?> descriptor, Object value) {
        if (owner.getMap() != this) {
            return false;
        }
        if (expected != null) {
            if (count < expected.added.length && expected.added[count].equals(descriptor)) {
                expectedValues[count++] = value;
                return true;
            }
            leaveExpected();
        }
        var name = descriptor.getName();
        if (names.containsKey(name) || base.getDescriptors().query(name, 0) != null) {
            return false;
        }
        names.put(name, descriptors.size());
        descriptors.add(descriptor);
        values.add(value);
        return true;
    }

    /** The index of {@code name}'s staged definition, or -1. */
    private int indexOf(Object name) {
        if (name == null) {
            return -1;
        }
        Integer i = expected != null ? expected.indexOf.get(name) : names.get(name);
        return i == null || (expected != null && i >= count) ? -1 : i;
    }

    /** Whether {@code key} is neither staged nor in the map staging started from. */
    private boolean isAbsent(Object key, int index) {
        return indexOf(key) < 0 && base.getDescriptors().query(key, index) == null;
    }

    /** The staged definition of {@code name}, or null if there is none. */
    SlotDescriptor<?, ?, ?> stagedDescriptor(Object name) {
        int i = indexOf(name);
        if (i < 0) {
            return null;
        }
        return expected != null ? expected.added[i] : descriptors.get(i);
    }

    /** The value staged for {@code name}, which must have a staged definition. */
    Object stagedValue(Object name) {
        int i = indexOf(name);
        return expected != null ? expectedValues[i] : values.get(i);
    }

    /** Installs the definitions so far on the global, if this is still its map. */
    void flush() {
        if (owner.getMap() != this) {
            return;
        }
        if (expected != null && count < expected.added.length) {
            leaveExpected();
        }
        ContextTemplate.GlobalLayout layout;
        Object[] staged;
        if (expected != null) {
            layout = expected;
            staged = expectedValues;
        } else if (descriptors.isEmpty()) {
            owner.setMap(base);
            return;
        } else {
            layout = template.globalLayout(base.getDescriptors(), descriptors);
            staged = values.toArray();
        }
        var target = layout.target;
        var newValues = base.valuesCopy(target.getStorageSize());
        var offsets = layout.offsets;
        for (int i = 0; i < offsets.length; i++) {
            newValues[offsets[i]] = staged[i];
        }
        owner.setMap(
                SlotMapOwner.createSlotMap(
                        target, owner, newValues, base instanceof ThreadSafeCompactSlotMap));
    }

    private SlotMap<Scriptable> real() {
        flush();
        return owner.getMap();
    }

    @Override
    public int size() {
        return real().size();
    }

    @Override
    public boolean isEmpty() {
        return real().isEmpty();
    }

    @Override
    public Slot<?, Scriptable, ?> modify(
            SlotMapOwner<Scriptable> owner, Object key, int index, int attributes) {
        return real().modify(owner, key, index, attributes);
    }

    @Override
    public Slot<?, Scriptable, ?> query(Object key, int index) {
        if (owner.getMap() == this && isAbsent(key, index)) {
            return null;
        }
        return real().query(key, index);
    }

    @Override
    public Object queryValue(Scriptable start, Object key, int index) {
        if (owner.getMap() == this && isAbsent(key, index)) {
            return Scriptable.NOT_FOUND;
        }
        return real().queryValue(start, key, index);
    }

    @Override
    public Object getAtOffset(Scriptable start, int offset, String name) {
        return real().getAtOffset(start, offset, name);
    }

    @Override
    public void putAtOffset(
            Scriptable start, Scriptable owner, int offset, String name, Object value) {
        real().putAtOffset(start, owner, offset, name, value);
    }

    @Override
    public boolean setValue(
            Scriptable start, Scriptable owner, Object key, int index, Object value) {
        return real().setValue(start, owner, key, index, value);
    }

    @Override
    public boolean setValueOrCreate(
            Scriptable start, Scriptable owner, Object key, int index, Object value) {
        return real().setValueOrCreate(start, owner, key, index, value);
    }

    @Override
    public boolean insertOrSet(
            Scriptable start,
            Scriptable owner,
            Object key,
            int index,
            Object value,
            boolean create,
            boolean isThrow) {
        return real().insertOrSet(start, owner, key, index, value, create, isThrow);
    }

    @Override
    public <S extends Slot<?, Scriptable, ?>> S compute(
            SlotMapOwner<Scriptable> owner,
            Object key,
            int index,
            SlotComputer<S, Scriptable> compute) {
        return real().compute(owner, key, index, compute);
    }

    @Override
    public <S extends Slot<?, Scriptable, ?>> S compute(
            SlotMapOwner<Scriptable> owner,
            CompoundOperationMap<Scriptable> mutableMap,
            Object key,
            int index,
            SlotComputer<S, Scriptable> compute) {
        return real().compute(owner, mutableMap, key, index, compute);
    }

    @Override
    public void add(SlotMapOwner<Scriptable> owner, Slot<?, Scriptable, ?> newSlot) {
        real().add(owner, newSlot);
    }

    @Override
    public void insert(
            SlotMapOwner<Scriptable> owner, Object key, int index, int attributes, Object value) {
        real().insert(owner, key, index, attributes, value);
    }

    @Override
    public int dirtySize() {
        return real().dirtySize();
    }

    @Override
    public CompoundOperationMap<Scriptable> startCompoundOp(
            SlotMapOwner<Scriptable> owner, boolean forWriting) {
        return real().startCompoundOp(owner, forWriting);
    }

    @Override
    public void writeMap(ObjectOutputStream out) throws IOException {
        real().writeMap(out);
    }

    @Override
    public SlotMap<Scriptable> copyMap(SlotMapOwner<Scriptable> newOwner) {
        return real().copyMap(newOwner);
    }

    @Override
    public Iterator<Slot<?, Scriptable, ?>> iterator() {
        return real().iterator();
    }
}
