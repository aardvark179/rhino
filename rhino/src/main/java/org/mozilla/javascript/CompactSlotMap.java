package org.mozilla.javascript;

import static org.mozilla.javascript.UniqueTag.NOT_FOUND;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Objects;
import java.util.concurrent.locks.StampedLock;

/**
 * The base of slot maps whose slots are described by a {@link CompactDescriptorMap}. Subclasses
 * hold the values, which {@link RegularCompactSlotMap} keeps in an array.
 */
public abstract class CompactSlotMap<T extends PropHolder<T>, O extends SlotMapOwner<T>>
        implements SlotMap<T> {

    /**
     * Adding a descriptor to a shared descriptor map copies it, so maps of this size or larger
     * switch to a private descriptor map which is modified in place.
     */
    static final int PRIVATE_DESCRIPTORS_SIZE = (1 << 10) + (1 << 9);

    static final int INITIAL_VALUES_SIZE = 4;

    protected final CompactDescriptorMap<T, O> descriptors;
    protected final O owner;

    protected CompactSlotMap(CompactDescriptorMap<T, O> descriptors, O owner) {
        this.descriptors = descriptors;
        this.owner = owner;
    }

    /** Populate this map's values from its descriptors. */
    final void populateValues(VarScope scope) {
        var holders = descriptors.holders();
        while (holders.hasNext()) {
            var holder = holders.next();
            holder.getDescriptor().populateValues(scope, holder, this);
        }
    }

    @Override
    public void add(SlotMapOwner<T> owner, Slot<?, T, ?> newSlot) {
        owner.setMap(adding(owner, newSlot));
    }

    /** Create a new map containing this map's slots and newSlot, without installing it. */
    CompactSlotMap<T, O> adding(SlotMapOwner<T> owner, Slot<?, T, ?> newSlot) {
        @SuppressWarnings("unchecked")
        var slot = (Slot<?, T, O>) newSlot;
        var newMap = replaceAddingDesc(owner, slot.getDescriptor());
        var holder = newMap.descriptors.query(slot.getName(), slot.getIndexOrHash());
        holder.descriptor.copyValues(slot, holder, newMap);
        return newMap;
    }

    @Override
    public <S extends Slot<?, T, ?>> S compute(
            SlotMapOwner<T> owner,
            CompoundOperationMap<T> mutableMap,
            Object key,
            int index,
            SlotComputer<S, T> compute) {
        var holder = descriptors.query(key, index);
        if (holder != null) {
            var slot = new EphemeralSlot<>(holder, this);
            return computeExisting(owner, mutableMap, key, index, compute, slot);
        } else {
            return computeNew(owner, mutableMap, key, index, compute);
        }
    }

    private <S extends Slot<?, T, ?>> S computeExisting(
            SlotMapOwner<T> owner,
            CompoundOperationMap<T> compoundOp,
            Object key,
            int index,
            SlotComputer<S, T> c,
            EphemeralSlot<?, T, O> slot) {
        S newSlot = c.compute(key, index, slot, compoundOp, owner);
        if (!compoundOp.touched) {
            if (newSlot == null) {
                // Need to delete this slot actually
                removeSlot(slot, compoundOp);
            } else if (newSlot instanceof EphemeralSlot
                    && ((EphemeralSlot<?, T, ?>) newSlot).isBoundTo(owner.getMap())) {
                // The computation has already installed its change in the current map.
                return newSlot;
            } else if (!Objects.equals(slot, newSlot)) {
                // Replace slot in hash table
                return replaceSlot(slot, newSlot);
            }
            return newSlot;
        } else {
            return compoundOp.compute(owner, compoundOp, key, index, (k, i, s, m, o) -> newSlot);
        }
    }

    private <S extends Slot<?, T, ?>> S computeNew(
            SlotMapOwner<T> owner,
            CompoundOperationMap<T> compoundOp,
            Object key,
            int index,
            SlotComputer<S, T> c) {
        S newSlot = c.compute(key, index, null, compoundOp, owner);
        if (newSlot != null) {
            if (!compoundOp.touched) {
                var newMap = adding(owner, newSlot);
                owner.setMap(newMap);
                // The new map holds copies of the slot's values, so return a slot backed by it.
                @SuppressWarnings("unchecked")
                var res = (S) newMap.dirtyQuery(newSlot.getName(), newSlot.getIndexOrHash());
                return res;
            } else {
                owner.getMap().add(owner, newSlot);
            }
        }
        return newSlot;
    }

    public void removeSlot(EphemeralSlot<?, T, O> s) {
        var newMap = replaceRemovingDesc(s.getDescriptor());
        owner.setMap(newMap);
    }

    /** Remove s as part of compoundOp, which may hold this map's lock. */
    void removeSlot(EphemeralSlot<?, T, O> s, CompoundOperationMap<T> compoundOp) {
        removeSlot(s);
    }

    public <S extends Slot<?, T, ?>> S replaceSlot(EphemeralSlot<?, T, O> s, S newSlot) {
        @SuppressWarnings("unchecked")
        var s2 = ((Slot<?, T, O>) newSlot);
        var newMap = replaceReplacingDesc(s.getDescriptor(), s2.getDescriptor());
        var target = newMap.dirtyQuery(s2.getName(), s2.getIndexOrHash());
        if (s2.getDescriptor().requiredStorage() > 0) {
            target.setRawValue(s2.getRawValue());
        }
        if (s2.getDescriptor().requiredStorage() == 3
                && newSlot instanceof Slot3
                && target instanceof Slot3) {
            var from = (Slot3) newSlot;
            var to = (Slot3) target;
            to.setRawValue2(from.getRawValue2());
            to.setRawValue3(from.getRawValue3());
        }
        owner.setMap(newMap);
        @SuppressWarnings("unchecked")
        var res = (S) target;
        return res;
    }

    public CompactSlotMap<T, O> replaceDesc(
            SlotDescriptor<?, T, O> oldDesc, SlotDescriptor<?, T, O> newDesc) {
        var newMap = replaceReplacingDesc(oldDesc, newDesc);
        owner.setMap(newMap);
        return newMap;
    }

    /**
     * The map currently installed on this map's owner. Operations which replace the map make this
     * one stale, but slots bound to it may still be in use.
     */
    SlotMap<T> currentMap() {
        return owner == null ? this : owner.getMap();
    }

    /**
     * Query a map without taking its lock. Callers inside a compound operation already hold the
     * lock, and the locks are not reentrant.
     */
    static <T extends PropHolder<T>> Slot<?, T, ?> queryWithoutLock(
            SlotMap<T> map, Object key, int index) {
        if (map instanceof CompactSlotMap) {
            return ((CompactSlotMap<T, ?>) map).dirtyQuery(key, index);
        } else if (map instanceof LockAwareSlotMap) {
            return ((LockAwareSlotMap<T>) map).queryWithLock(key, index);
        }
        return map.query(key, index);
    }

    @Override
    public boolean isEmpty() {
        return descriptors.isEmpty();
    }

    @Override
    public Slot<?, T, ?> modify(SlotMapOwner<T> owner, Object key, int index, int attributes) {
        var holder = descriptors.query(key, index);
        if (holder != null) {
            return new EphemeralSlot<>(holder, this);
        } else {
            var newDesc = new SimpleDescriptor<T, O>(key, index, (short) attributes);
            var newMap = replaceAddingDesc(owner, newDesc);
            owner.setMap(newMap);
            return new EphemeralSlot<>(newMap.descriptors.query(key, index), newMap);
        }
    }

    @Override
    public void insert(SlotMapOwner<T> owner, Object key, int index, int attributes, Object value) {
        // Kept small so that it is inlined even where a call site for one kind of map is rare.
        owner.setMap(inserting(owner, key, index, attributes, value));
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean insertOrSet(
            T start,
            T owner,
            Object key,
            int index,
            Object value,
            boolean create,
            boolean isThrow) {
        var holder = descriptors.query(key, index);
        if (holder == null) {
            if (!create) {
                return owner == start;
            }
            insert((SlotMapOwner<T>) owner, key, index, 0, value);
            return true;
        }
        return holder.getDescriptor().setValue(this, holder, value, owner, start, isThrow);
    }

    private CompactSlotMap<T, O> inserting(
            SlotMapOwner<T> owner, Object key, int index, int attributes, Object value) {
        var newDesc = new SimpleDescriptor<T, O>(key, index, (short) attributes);
        var newMap = replaceAddingDesc(owner, newDesc);
        newMap.setInValues(newMap.descriptors.query(key, index), value);
        return newMap;
    }

    final DescriptorHolder<T, O> queryHolder(Object key, int index) {
        return descriptors.query(key, index);
    }

    protected CompactSlotMap<T, O> replaceAddingDesc(
            SlotMapOwner<T> owner, SlotDescriptor<?, T, O> newDesc) {
        if (descriptors.isEmpty()) {
            return singleEntryMap(owner, newDesc);
        }
        CompactDescriptorMap<T, O> newDescs;
        if (descriptors.isPrivate()) {
            assert currentMap() == this;
            descriptors.addInPlace(newDesc);
            newDescs = descriptors;
        } else if (descriptors.size() >= PRIVATE_DESCRIPTORS_SIZE) {
            newDescs = descriptors.privateCopy();
            newDescs.addInPlace(newDesc);
        } else {
            newDescs = descriptors.adding(newDesc);
        }
        return copyMap(newDescs, this.owner, valuesForAdding(newDescs));
    }

    /**
     * Create a map with newDescs, which must be this map's shared descriptors with one plain value
     * descriptor added at offset, holding value. The new map is not installed.
     */
    CompactSlotMap<T, O> addingAt(CompactDescriptorMap<T, O> newDescs, int offset, Object value) {
        var newValues = valuesForAdding(newDescs);
        newValues[offset] = value;
        return copyMap(newDescs, this.owner, newValues);
    }

    /**
     * Create a map for owner with newDescs, which must be a cached single entry descriptor map
     * holding a plain value descriptor at offset, holding value. This map must be empty. The new
     * map is not installed.
     */
    @SuppressWarnings("unchecked")
    CompactSlotMap<T, O> addingFirst(
            SlotMapOwner<T> owner, CompactDescriptorMap<T, O> newDescs, int offset, Object value) {
        var values = getValues();
        var newValues =
                values.length >= newDescs.getStorageSize() ? values : initialValues(newDescs);
        newValues[offset] = value;
        return copyMap(newDescs, (O) owner, newValues);
    }

    /** A new values array for a map with the single entry descriptors newDescs. */
    static Object[] initialValues(CompactDescriptorMap<?, ?> newDescs) {
        return new Object[Math.max(newDescs.getStorageSize(), INITIAL_VALUES_SIZE)];
    }

    /**
     * The values for a map with newDescs, which must be this map's descriptors with one more added,
     * sharing this map's values array if it is large enough.
     */
    Object[] valuesForAdding(CompactDescriptorMap<T, O> newDescs) {
        var values = getValues();
        if (values.length >= newDescs.getStorageSize()) {
            return values;
        }
        var newValues = new Object[Math.max(newDescs.getStorageSize(), values.length * 2)];
        System.arraycopy(values, 0, newValues, 0, values.length);
        return newValues;
    }

    CompactSlotMap<T, O> replaceRemovingDesc(SlotDescriptor<?, T, O> desc) {
        var values = getValues();
        var holder = descriptors.query(desc.getName(), desc.getIndexOrHash());
        CompactDescriptorMap<T, O> newDescs;
        if (descriptors.isPrivate()) {
            assert currentMap() == this;
            descriptors.removeInPlace(desc);
            newDescs = descriptors;
        } else {
            newDescs =
                    CompactDescriptorMap.Builder.startingWith(descriptors)
                            .excludingDescriptor(desc)
                            .build();
        }
        Object[] newValues;
        if (desc.requiredStorage() > 0) {
            if (desc.requiredStorage() == 3) {
                values[holder.getOffset() + 2] = null;
                values[holder.getOffset() + 1] = null;
            }
            values[holder.getOffset()] = null;
        }
        if (values.length < newDescs.getStorageSize()) {
            newValues = new Object[newDescs.getStorageSize()];
            System.arraycopy(values, 0, newValues, 0, values.length);
        } else {
            newValues = values;
        }
        return compactIfFragmented(newDescs, newValues);
    }

    CompactSlotMap<T, O> replaceReplacingDesc(
            SlotDescriptor<?, T, O> desc, SlotDescriptor<?, T, O> newDesc) {
        var values = getValues();
        var holder = descriptors.query(desc.getName(), desc.getIndexOrHash());
        CompactDescriptorMap<T, O> newDescs;
        if (descriptors.isPrivate()) {
            assert currentMap() == this;
            descriptors.replaceInPlace(desc, newDesc);
            newDescs = descriptors;
        } else {
            newDescs = descriptors.replacing(desc, newDesc);
        }
        Object[] newValues;
        if (values.length < newDescs.getStorageSize()) {
            newValues = new Object[newDescs.getStorageSize()];
            System.arraycopy(values, 0, newValues, 0, values.length);
        } else {
            newValues = values;
        }
        var newHolder = newDescs.query(newDesc.getName(), newDesc.getIndexOrHash());
        if (newHolder.getOffset() != holder.getOffset()) {
            // The descriptor needed more storage, so it was moved; clear its old storage.
            Arrays.fill(
                    newValues,
                    holder.getOffset(),
                    holder.getOffset() + desc.requiredStorage(),
                    null);
        }
        return compactIfFragmented(newDescs, newValues);
    }

    /**
     * Create a map with newDescs and newValues, rebuilding a private descriptor map and its values
     * without gaps if removed or moved descriptors have left too much unused space.
     */
    private CompactSlotMap<T, O> compactIfFragmented(
            CompactDescriptorMap<T, O> newDescs, Object[] newValues) {
        if (!newDescs.isPrivate() || !newDescs.isFragmented()) {
            return copyMap(newDescs, this.owner, newValues);
        }
        var builder = new CompactDescriptorMap.Builder<T, O>();
        var holders = newDescs.holders();
        while (holders.hasNext()) {
            builder = builder.withDescriptor(holders.next().descriptor);
        }
        var compacted = builder.buildPrivate();
        var compactedValues = new Object[compacted.getStorageSize()];
        holders = newDescs.holders();
        var compactedHolders = compacted.holders();
        while (holders.hasNext()) {
            var from = holders.next();
            var to = compactedHolders.next();
            System.arraycopy(
                    newValues,
                    from.getOffset(),
                    compactedValues,
                    to.getOffset(),
                    from.descriptor.requiredStorage());
        }
        return copyMap(compacted, this.owner, compactedValues);
    }

    /**
     * A new map for owner with descriptors and values, which must be sized to the descriptors'
     * storage. Descriptors with no entries give the shared empty map and those with one give a
     * single entry map. Only for building maps afresh, never for replacing a regular map.
     */
    @SuppressWarnings("unchecked")
    static <T extends PropHolder<T>, O extends SlotMapOwner<T>> CompactSlotMap<T, O> create(
            CompactDescriptorMap<T, O> descriptors, O owner, Object[] values, boolean threadSafe) {
        if (!descriptors.isPrivate()) {
            if (descriptors.isEmpty()) {
                return (CompactSlotMap<T, O>)
                        (threadSafe
                                ? SlotMapOwner.THREAD_SAFE_EMPTY_SLOT_MAP
                                : SlotMapOwner.EMPTY_SLOT_MAP);
            } else if (descriptors.size() == 1) {
                Object v0 = values.length > 0 ? values[0] : null;
                Object v1 = values.length > 1 ? values[1] : null;
                Object v2 = values.length > 2 ? values[2] : null;
                return threadSafe
                        ? new ThreadSafeSingleEntryCompactSlotMap<>(
                                descriptors, owner, v0, v1, v2, new StampedLock())
                        : new SingleEntryCompactSlotMap<>(descriptors, owner, v0, v1, v2);
            }
        }
        if (threadSafe) {
            return new ThreadSafeRegularCompactSlotMap<>(
                    descriptors, owner, values, new StampedLock());
        }
        return new RegularCompactSlotMap<>(descriptors, owner, values);
    }

    /**
     * A new map for owner with descriptors, whose values are populated by the descriptors, chosen
     * as {@link #create(CompactDescriptorMap, Object, Object[], boolean)}.
     */
    static <T extends PropHolder<T>, O extends SlotMapOwner<T>> CompactSlotMap<T, O> create(
            VarScope scope, CompactDescriptorMap<T, O> descriptors, O owner, boolean threadSafe) {
        if (!descriptors.isPrivate() && descriptors.size() <= 1) {
            var map = create(descriptors, owner, ScriptRuntime.emptyArgs, threadSafe);
            if (!descriptors.isEmpty()) {
                var holder = descriptors.getFirst();
                holder.getDescriptor().populateValues(scope, holder, map);
            }
            return map;
        }
        if (threadSafe) {
            return new ThreadSafeRegularCompactSlotMap<>(scope, descriptors, owner);
        }
        return new RegularCompactSlotMap<>(scope, descriptors, owner);
    }

    /** Create a map for owner holding only newDesc, using the cached single entry descriptors. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    protected CompactSlotMap<T, O> singleEntryMap(
            SlotMapOwner<T> owner, SlotDescriptor<?, T, O> newDesc) {
        CompactDescriptorMap<T, O> newDescs = CompactDescriptorMap.getMap((SlotDescriptor) newDesc);
        var values = getValues();
        var newValues =
                values.length >= newDescs.getStorageSize() ? values : initialValues(newDescs);
        return copyMap(newDescs, (O) owner, newValues);
    }

    /** Whether the map holds a slot for key or index, without creating a slot. */
    boolean has(Object key, int index) {
        return descriptors.query(key, index) != null;
    }

    @Override
    public Slot<?, T, ?> query(Object key, int index) {
        return dirtyQuery(key, index);
    }

    Slot<?, T, ?> dirtyQuery(Object key, int index) {
        var holder = descriptors.query(key, index);
        if (holder != null) {
            return new EphemeralSlot<>(holder, this);
        }
        return null;
    }

    @Override
    public Object queryValue(T start, Object key, int index) {
        var holder = descriptors.query(key, index);
        if (holder != null) {
            return holder.getDescriptor().getValue(this, holder, start);
        }
        return NOT_FOUND;
    }

    @Override
    public Object getAtOffset(T start, int offset, String name) {
        return getValues()[offset];
    }

    @Override
    public void putAtOffset(T start, T owner, int offset, String name, Object value) {
        getValues()[offset] = value;
    }

    @Override
    public int size() {
        return descriptors.size();
    }

    @Override
    public Iterator<Slot<?, T, ?>> iterator() {
        return new Iter<T, O>(descriptors.holders(), this);
    }

    Object getInValues(DescriptorHolder<T, O> holder) {
        return getValues()[holder.getOffset()];
    }

    void setInValues(DescriptorHolder<T, O> holder, Object value) {
        getValues()[holder.getOffset()] = value;
    }

    Object getInValues2(DescriptorHolder<T, O> holder) {
        return getValues()[holder.getOffset() + 1];
    }

    void setInValues2(DescriptorHolder<T, O> holder, Object value) {
        getValues()[holder.getOffset() + 1] = value;
    }

    Object getInValues3(DescriptorHolder<T, O> holder) {
        return getValues()[holder.getOffset() + 2];
    }

    void setInValues3(DescriptorHolder<T, O> holder, Object value) {
        getValues()[holder.getOffset() + 2] = value;
    }

    final O getOwner() {
        return owner;
    }

    final CompactDescriptorMap<T, O> getDescriptors() {
        return descriptors;
    }

    /** This map's values array, or null if it keeps its values in fields. */
    abstract Object[] getValues();

    /** The value at offset, read directly from the values array where this map has one. */
    final Object valueAt(int offset) {
        var values = getValues();
        return values != null ? values[offset] : getAtOffset(null, offset, null);
    }

    /** Set the value at offset, written directly to the values array where this map has one. */
    final void setValueAt(int offset, Object value) {
        var values = getValues();
        if (values != null) {
            values[offset] = value;
        } else {
            putAtOffset(null, null, offset, null, value);
        }
    }

    /** A copy of this map's values, of length size, laid out by this map's descriptors. */
    Object[] valuesCopy(int size) {
        return Arrays.copyOf(getValues(), size);
    }

    /**
     * Whether map is a plain, non thread safe, compact map, or single entry map, whose values may
     * be accessed by inline caches without locking.
     */
    static boolean isPlain(SlotMap<?> map) {
        var c = map.getClass();
        return c == RegularCompactSlotMap.class || c == SingleEntryCompactSlotMap.class;
    }

    /** Whether map is a plain compact map, as {@link #isPlain}, or the shared empty map. */
    static boolean isPlainOrEmpty(SlotMap<?> map) {
        var c = map.getClass();
        return c == RegularCompactSlotMap.class
                || c == SingleEntryCompactSlotMap.class
                || c == EmptyCompactSlotMap.class;
    }

    private static class Iter<T extends PropHolder<T>, O extends SlotMapOwner<T>>
            implements Iterator<Slot<?, T, ?>> {
        Iterator<DescriptorHolder<T, O>> holders;
        CompactSlotMap<T, O> map;

        Iter(Iterator<DescriptorHolder<T, O>> holders, CompactSlotMap<T, O> map) {
            this.holders = holders;
            this.map = map;
        }

        public boolean hasNext() {
            return holders.hasNext();
        }

        public Slot<?, T, ?> next() {
            return new EphemeralSlot<>(holders.next(), map);
        }
    }

    public void debugPrint() {
        var values = getValues();
        var holders = descriptors.holders();
        System.err.println("Compact map:");
        while (holders.hasNext()) {
            var holder = holders.next();
            System.err.printf(
                    "    %s, %d : %d = %s\n",
                    holder.descriptor.getName(),
                    holder.descriptor.getIndexOrHash(),
                    holder.getOffset(),
                    values[holder.getOffset()]);
        }
    }

    @Override
    public void writeMap(ObjectOutputStream out) throws IOException {
        var values = getValues();
        out.writeBoolean(true);
        out.writeInt(descriptors.size());
        var holders = descriptors.holders();
        while (holders.hasNext()) {
            var holder = holders.next();
            out.writeObject(holder.descriptor);
            for (int i = 0; i < holder.descriptor.requiredStorage(); i++) {
                if (holder.descriptor.isValueSerializable(i)) {
                    out.writeObject(values[holder.getOffset() + i]);
                }
            }
        }
    }

    static <T extends PropHolder<T>, O extends SlotMapOwner<T>> CompactSlotMap<T, O> readMap(
            ObjectInputStream in, O owner) throws IOException, ClassNotFoundException {
        int size = in.readInt();
        var builder = new CompactDescriptorMap.Builder<T, O>();
        var descValues = new ArrayList<Object>();
        for (int i = 0; i < size; i++) {
            @SuppressWarnings("unchecked")
            var desc = (SlotDescriptor<?, T, O>) in.readObject();
            builder = builder.withDescriptor(desc);
            for (int j = 0; j < desc.requiredStorage(); j++) {
                descValues.add(desc.isValueSerializable(j) ? in.readObject() : null);
            }
        }
        var descriptors =
                size >= PRIVATE_DESCRIPTORS_SIZE ? builder.buildPrivate() : builder.build();
        var values = new Object[descriptors.getStorageSize()];
        int pos = 0;
        var holders = descriptors.holders();
        while (holders.hasNext()) {
            var holder = holders.next();
            for (int j = 0; j < holder.descriptor.requiredStorage(); j++) {
                values[holder.getOffset() + j] = descValues.get(pos++);
            }
        }
        Context cx = Context.getCurrentContext();
        boolean threadSafe = (cx != null) && cx.hasFeature(Context.FEATURE_THREAD_SAFE_OBJECTS);
        return create(descriptors, owner, values, threadSafe);
    }

    /** The descriptors for a copy of this map, which may not share a private descriptor map. */
    CompactDescriptorMap<T, O> copyDescriptors() {
        return descriptors.isPrivate() ? descriptors.privateCopy() : descriptors;
    }

    protected CompactSlotMap<T, O> copyMap(
            CompactDescriptorMap<T, O> descriptors, O owner, Object[] values) {
        return new RegularCompactSlotMap<>(descriptors, owner, values);
    }
}
