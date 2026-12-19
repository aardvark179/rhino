package org.mozilla.javascript;

import static org.mozilla.javascript.UniqueTag.NOT_FOUND;

import java.util.concurrent.locks.StampedLock;

/** The base of thread safe compact slot maps, guarding their slots with a lock. */
abstract class ThreadSafeCompactSlotMap<T extends PropHolder<T>, O extends SlotMapOwner<T>>
        extends CompactSlotMap<T, O> implements LockAwareSlotMap<T> {

    private final StampedLock lock;

    protected ThreadSafeCompactSlotMap(
            CompactDescriptorMap<T, O> descriptors, O owner, StampedLock lock) {
        super(descriptors, owner);
        this.lock = lock;
    }

    @Override
    public int size() {
        long stamp = lock.tryOptimisticRead();
        int s = super.size();
        if (lock.validate(stamp)) {
            return s;
        }

        stamp = lock.readLock();
        try {
            return super.size();
        } finally {
            lock.unlockRead(stamp);
        }
    }

    @Override
    public int dirtySize() {
        assert lock.isReadLocked() || lock.isWriteLocked();
        return super.size();
    }

    @Override
    public boolean isEmpty() {
        long stamp = lock.tryOptimisticRead();
        boolean e = super.isEmpty();
        if (lock.validate(stamp)) {
            return e;
        }

        stamp = lock.readLock();
        try {
            return super.isEmpty();
        } finally {
            lock.unlockRead(stamp);
        }
    }

    @Override
    public Slot<?, T, ?> modify(SlotMapOwner<T> owner, Object key, int index, int attributes) {
        final long stamp = lock.writeLock();
        var current = owner.getMap();
        if (current != this) {
            lock.unlockWrite(stamp);
            return current.modify(owner, key, index, attributes);
        }
        try {
            return super.modify(owner, key, index, attributes);
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    @Override
    public <S extends Slot<?, T, ?>> S compute(
            SlotMapOwner<T> owner,
            CompoundOperationMap<T> mutableMap,
            Object key,
            int index,
            SlotComputer<S, T> c) {
        final long stamp = lock.writeLock();
        var current = owner.getMap();
        if (current != this) {
            lock.unlockWrite(stamp);
            return current.compute(owner, mutableMap, key, index, c);
        }
        try {
            return super.compute(owner, mutableMap, key, index, c);
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    @Override
    public Slot<?, T, ?> query(Object key, int index) {
        // A private descriptor map is modified in place, so can't be read optimistically.
        if (!descriptors.isPrivate()) {
            long stamp = lock.tryOptimisticRead();
            var s = super.query(key, index);
            if (lock.validate(stamp)) {
                return s;
            }
        }

        long stamp = lock.readLock();
        try {
            return super.query(key, index);
        } finally {
            lock.unlockRead(stamp);
        }
    }

    @Override
    public Object queryValue(T start, Object key, int index) {
        if (!descriptors.isPrivate()) {
            return super.queryValue(start, key, index);
        }
        DescriptorHolder<T, O> holder;
        long stamp = lock.readLock();
        try {
            holder = queryHolder(key, index);
        } finally {
            lock.unlockRead(stamp);
        }
        // Getters may run arbitrary code, so are called without the lock.
        return holder == null ? NOT_FOUND : holder.getDescriptor().getValue(this, holder, start);
    }

    @Override
    boolean has(Object key, int index) {
        if (!descriptors.isPrivate()) {
            return super.has(key, index);
        }
        long stamp = lock.readLock();
        try {
            return super.has(key, index);
        } finally {
            lock.unlockRead(stamp);
        }
    }

    @Override
    public Object getAtOffset(T start, int offset, String name) {
        long stamp = lock.tryOptimisticRead();
        var v = super.getAtOffset(start, offset, name);
        if (lock.validate(stamp)) {
            return v;
        }

        stamp = lock.readLock();
        try {
            return super.getAtOffset(start, offset, name);
        } finally {
            lock.unlockRead(stamp);
        }
    }

    @Override
    public void putAtOffset(T start, T owner, int offset, String name, Object value) {
        final long stamp = lock.writeLock();
        var current = currentMap();
        if (current != this) {
            lock.unlockWrite(stamp);
            current.putAtOffset(start, owner, offset, name, value);
            return;
        }
        try {
            super.putAtOffset(start, owner, offset, name, value);
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    @Override
    public void add(SlotMapOwner<T> owner, Slot<?, T, ?> newSlot) {
        final long stamp = lock.writeLock();
        var current = owner.getMap();
        if (current != this) {
            lock.unlockWrite(stamp);
            current.add(owner, newSlot);
            return;
        }
        try {
            super.add(owner, newSlot);
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    @Override
    public void insert(SlotMapOwner<T> owner, Object key, int index, int attributes, Object value) {
        final long stamp = lock.writeLock();
        var current = owner.getMap();
        if (current != this) {
            lock.unlockWrite(stamp);
            current.insert(owner, key, index, attributes, value);
            return;
        }
        try {
            super.insert(owner, key, index, attributes, value);
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    /**
     * The slot is found or inserted, and plain values set, while holding the lock. Other
     * descriptors may run arbitrary code, so their values are set without it.
     */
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
        final long stamp = lock.writeLock();
        var current = currentMap();
        if (current != this) {
            lock.unlockWrite(stamp);
            return current.insertOrSet(start, owner, key, index, value, create, isThrow);
        }
        DescriptorHolder<T, O> holder;
        try {
            holder = queryHolder(key, index);
            if (holder == null) {
                if (!create) {
                    return owner == start;
                }
                super.insert((SlotMapOwner<T>) owner, key, index, 0, value);
                return true;
            }
            if (holder.getDescriptor().isPlainValue()) {
                return holder.getDescriptor().setValue(this, holder, value, owner, start, isThrow);
            }
        } finally {
            lock.unlockWrite(stamp);
        }
        return holder.getDescriptor().setValue(this, holder, value, owner, start, isThrow);
    }

    @Override
    public void addWithLock(SlotMapOwner<T> owner, Slot<?, T, ?> newSlot) {
        super.add(owner, newSlot);
    }

    @Override
    public <S extends Slot<?, T, ?>> S computeWithLock(
            SlotMapOwner<T> owner,
            CompoundOperationMap<T> mutableMap,
            Object key,
            int index,
            SlotComputer<S, T> compute) {
        return super.compute(owner, mutableMap, key, index, compute);
    }

    @Override
    public boolean isEmptyWithLock() {
        return super.isEmpty();
    }

    @Override
    public Slot<?, T, ?> modifyWithLock(
            SlotMapOwner<T> owner, Object key, int index, int attributes) {
        return super.modify(owner, key, index, attributes);
    }

    @Override
    public Slot<?, T, ?> queryWithLock(Object key, int index) {
        return super.query(key, index);
    }

    @Override
    public int sizeWithLock() {
        return super.size();
    }

    /**
     * Another thread may replace this map while this one waits for its lock, so the operation goes
     * to the owner's current map instead, which may not share the lock.
     */
    @Override
    public CompoundOperationMap<T> startCompoundOp(SlotMapOwner<T> owner, boolean forWriting) {
        long stamp = forWriting ? lock.writeLock() : lock.readLock();
        var current = owner.getMap();
        if (current != this) {
            lock.unlock(stamp);
            return current.startCompoundOp(owner, forWriting);
        }
        return new ThreadSafeCompoundOperationMap<T>(owner, this, stamp);
    }

    StampedLock getLock() {
        return lock;
    }

    @Override
    public long getReadLock() {
        return lock.readLock();
    }

    @Override
    public long getWriteLock() {
        return lock.writeLock();
    }

    @Override
    public void releaseLock(long stamp) {
        lock.unlock(stamp);
    }

    @Override
    protected ThreadSafeCompactSlotMap<T, O> copyMap(
            CompactDescriptorMap<T, O> descriptors, O owner, Object[] values) {
        return new ThreadSafeRegularCompactSlotMap<>(descriptors, owner, values, lock);
    }
}
