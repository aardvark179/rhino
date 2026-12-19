package org.mozilla.javascript;

import static org.mozilla.javascript.UniqueTag.NOT_FOUND;

import java.io.IOException;
import java.io.ObjectOutputStream;
import java.util.concurrent.locks.StampedLock;

/**
 * A thread safe map holding exactly one slot, whose values are kept in fields, as {@link
 * SingleEntryCompactSlotMap}. Its descriptors are never private, so queries need no lock. Maps
 * replacing it while the lock may be held share its lock.
 */
final class ThreadSafeSingleEntryCompactSlotMap<T extends PropHolder<T>, O extends SlotMapOwner<T>>
        extends ThreadSafeCompactSlotMap<T, O> {

    private Object v0;
    private Object v1;
    private Object v2;

    ThreadSafeSingleEntryCompactSlotMap(
            CompactDescriptorMap<T, O> descriptors,
            O owner,
            Object v0,
            Object v1,
            Object v2,
            StampedLock lock) {
        super(descriptors, owner, lock);
        assert descriptors.size() == 1 && !descriptors.isPrivate();
        assert descriptors.flatDescs[0] == descriptors.getFirst()
                && descriptors.getFirst().getOffset() == 0;
        this.v0 = v0;
        this.v1 = v1;
        this.v2 = v2;
    }

    private DescriptorHolder<T, O> holder() {
        return descriptors.flatDescs[0];
    }

    @Override
    Object[] getValues() {
        return null;
    }

    @Override
    public boolean isEmpty() {
        return false;
    }

    @Override
    public boolean isEmptyWithLock() {
        return false;
    }

    @Override
    public int size() {
        return 1;
    }

    @Override
    public int dirtySize() {
        return 1;
    }

    @Override
    public int sizeWithLock() {
        return 1;
    }

    @Override
    boolean has(Object key, int index) {
        return SingleEntryCompactSlotMap.match(holder(), key, index) != null;
    }

    @Override
    public Slot<?, T, ?> query(Object key, int index) {
        return dirtyQuery(key, index);
    }

    @Override
    public Slot<?, T, ?> queryWithLock(Object key, int index) {
        return dirtyQuery(key, index);
    }

    @Override
    Slot<?, T, ?> dirtyQuery(Object key, int index) {
        var h = SingleEntryCompactSlotMap.match(holder(), key, index);
        return h == null ? null : new EphemeralSlot<>(h, this);
    }

    @Override
    public Object queryValue(T start, Object key, int index) {
        var h = SingleEntryCompactSlotMap.match(holder(), key, index);
        return h == null ? NOT_FOUND : h.getDescriptor().getValue(this, h, start);
    }

    @Override
    public Object getAtOffset(T start, int offset, String name) {
        var lock = getLock();
        long stamp = lock.tryOptimisticRead();
        var v = SingleEntryCompactSlotMap.valueAt(offset, v0, v1, v2);
        if (lock.validate(stamp)) {
            return v;
        }

        stamp = lock.readLock();
        try {
            return SingleEntryCompactSlotMap.valueAt(offset, v0, v1, v2);
        } finally {
            lock.unlockRead(stamp);
        }
    }

    @Override
    public void putAtOffset(T start, T owner, int offset, String name, Object value) {
        var lock = getLock();
        final long stamp = lock.writeLock();
        var current = currentMap();
        if (current != this) {
            lock.unlockWrite(stamp);
            current.putAtOffset(start, owner, offset, name, value);
            return;
        }
        try {
            switch (offset) {
                case 0:
                    v0 = value;
                    break;
                case 1:
                    v1 = value;
                    break;
                case 2:
                    v2 = value;
                    break;
                default:
                    throw new ArrayIndexOutOfBoundsException(offset);
            }
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    @Override
    Object getInValues(DescriptorHolder<T, O> holder) {
        return v0;
    }

    @Override
    void setInValues(DescriptorHolder<T, O> holder, Object value) {
        v0 = value;
    }

    @Override
    Object getInValues2(DescriptorHolder<T, O> holder) {
        return v1;
    }

    @Override
    void setInValues2(DescriptorHolder<T, O> holder, Object value) {
        v1 = value;
    }

    @Override
    Object getInValues3(DescriptorHolder<T, O> holder) {
        return v2;
    }

    @Override
    void setInValues3(DescriptorHolder<T, O> holder, Object value) {
        v2 = value;
    }

    @Override
    Object[] valuesForAdding(CompactDescriptorMap<T, O> newDescs) {
        return SingleEntryCompactSlotMap.valuesArray(
                Math.max(newDescs.getStorageSize(), INITIAL_VALUES_SIZE),
                holder().descriptor.requiredStorage(),
                v0,
                v1,
                v2);
    }

    @Override
    Object[] valuesCopy(int size) {
        return SingleEntryCompactSlotMap.valuesArray(
                size, holder().descriptor.requiredStorage(), v0, v1, v2);
    }

    /**
     * Removing the slot inside a compound operation leaves an empty map sharing this map's lock, so
     * the operation keeps excluding other threads, and the shared empty map otherwise.
     */
    @Override
    @SuppressWarnings("unchecked")
    void removeSlot(EphemeralSlot<?, T, O> s, CompoundOperationMap<T> compoundOp) {
        if (compoundOp instanceof ThreadSafeCompoundOperationMap) {
            removeSlot(s);
        } else {
            getOwner().setMap((SlotMap<T>) SlotMapOwner.THREAD_SAFE_EMPTY_SLOT_MAP);
        }
    }

    @Override
    CompactSlotMap<T, O> replaceRemovingDesc(SlotDescriptor<?, T, O> desc) {
        return new ThreadSafeRegularCompactSlotMap<>(
                new CompactDescriptorMap.Builder<T, O>().build(),
                getOwner(),
                new Object[0],
                getLock());
    }

    @Override
    CompactSlotMap<T, O> replaceReplacingDesc(
            SlotDescriptor<?, T, O> desc, SlotDescriptor<?, T, O> newDesc) {
        int storage = newDesc.requiredStorage();
        return new ThreadSafeSingleEntryCompactSlotMap<>(
                SingleEntryCompactSlotMap.descriptorsFor(newDesc),
                getOwner(),
                storage > 0 ? v0 : null,
                storage == 3 ? v1 : null,
                storage == 3 ? v2 : null,
                getLock());
    }

    @Override
    public void debugPrint() {
        System.err.println("Single entry thread safe compact map:");
        System.err.printf(
                "    %s, %d : 0 = %s\n",
                holder().descriptor.getName(), holder().descriptor.getIndexOrHash(), v0);
    }

    @Override
    public void writeMap(ObjectOutputStream out) throws IOException {
        SingleEntryCompactSlotMap.writeSingle(out, holder().descriptor, v0, v1, v2);
    }

    @Override
    @SuppressWarnings("unchecked")
    public SlotMap<T> copyMap(SlotMapOwner<T> newOwner) {
        var lock = getLock();
        long stamp = lock.readLock();
        try {
            return new ThreadSafeSingleEntryCompactSlotMap<>(
                    descriptors, (O) newOwner, v0, v1, v2, new StampedLock());
        } finally {
            lock.unlockRead(stamp);
        }
    }
}
