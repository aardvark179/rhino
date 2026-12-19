package org.mozilla.javascript;

import java.util.concurrent.locks.StampedLock;

/** A thread safe compact slot map holding its values in an array laid out by its descriptors. */
class ThreadSafeRegularCompactSlotMap<T extends PropHolder<T>, O extends SlotMapOwner<T>>
        extends ThreadSafeCompactSlotMap<T, O> {

    private final Object[] values;

    ThreadSafeRegularCompactSlotMap(O owner) {
        this(owner, 0);
    }

    ThreadSafeRegularCompactSlotMap(O owner, int capacity) {
        super(new CompactDescriptorMap.Builder<T, O>().build(), owner, new StampedLock());
        this.values = new Object[capacity];
    }

    ThreadSafeRegularCompactSlotMap(
            VarScope scope, CompactDescriptorMap<T, O> descriptors, O owner) {
        super(descriptors, owner, new StampedLock());
        this.values = new Object[descriptors.getStorageSize()];
        populateValues(scope);
    }

    ThreadSafeRegularCompactSlotMap(
            CompactDescriptorMap<T, O> descriptors, O owner, Object[] values, StampedLock lock) {
        super(descriptors, owner, lock);
        this.values = values;
    }

    @Override
    final Object[] getValues() {
        return values;
    }

    @Override
    @SuppressWarnings("unchecked")
    public SlotMap<T> copyMap(SlotMapOwner<T> newOwner) {
        var lock = getLock();
        long stamp = lock.readLock();
        try {
            return new ThreadSafeRegularCompactSlotMap<>(
                    copyDescriptors(), (O) newOwner, values.clone(), new StampedLock());
        } finally {
            lock.unlockRead(stamp);
        }
    }
}
