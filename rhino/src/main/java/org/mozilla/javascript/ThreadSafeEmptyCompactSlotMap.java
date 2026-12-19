package org.mozilla.javascript;

import static org.mozilla.javascript.UniqueTag.NOT_FOUND;

import java.io.IOException;
import java.io.ObjectOutputStream;
import java.util.Collections;
import java.util.Iterator;
import java.util.concurrent.locks.StampedLock;

/**
 * A thread safe map with no slots which may be shared between owners. It has no values array and
 * never takes its lock; operations which add a slot build a new map with its own lock and try to
 * install it on the owner, retrying against the owner's current map if another thread replaced it
 * first.
 */
final class ThreadSafeEmptyCompactSlotMap<T extends PropHolder<T>, O extends SlotMapOwner<T>>
        extends ThreadSafeCompactSlotMap<T, O> {

    ThreadSafeEmptyCompactSlotMap() {
        super(new CompactDescriptorMap.Builder<T, O>().build(), null, new StampedLock());
    }

    @Override
    Object[] getValues() {
        return null;
    }

    @Override
    public Slot<?, T, ?> modify(SlotMapOwner<T> owner, Object key, int index, int attributes) {
        var newMap =
                replaceAddingDesc(
                        owner, new SimpleDescriptor<T, O>(key, index, (short) attributes));
        var currentMap = SlotMapOwner.ThreadedAccess.checkAndReplaceMap(owner, this, newMap);
        if (currentMap != this) {
            return currentMap.modify(owner, key, index, attributes);
        }
        return newMap.dirtyQuery(key, index);
    }

    @Override
    public void insert(SlotMapOwner<T> owner, Object key, int index, int attributes, Object value) {
        var newMap =
                replaceAddingDesc(
                        owner, new SimpleDescriptor<T, O>(key, index, (short) attributes));
        newMap.setInValues(newMap.queryHolder(key, index), value);
        var currentMap = SlotMapOwner.ThreadedAccess.checkAndReplaceMap(owner, this, newMap);
        if (currentMap != this) {
            currentMap.insert(owner, key, index, attributes, value);
        }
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
        if (!create) {
            return owner == start;
        }
        insert((SlotMapOwner<T>) owner, key, index, 0, value);
        return true;
    }

    @Override
    public void add(SlotMapOwner<T> owner, Slot<?, T, ?> newSlot) {
        if (newSlot != null) {
            var newMap = adding(owner, newSlot);
            var currentMap = SlotMapOwner.ThreadedAccess.checkAndReplaceMap(owner, this, newMap);
            if (currentMap != this) {
                currentMap.add(owner, newSlot);
            }
        }
    }

    @Override
    public <S extends Slot<?, T, ?>> S compute(
            SlotMapOwner<T> owner,
            CompoundOperationMap<T> compoundOp,
            Object key,
            int index,
            SlotComputer<S, T> c) {
        var newSlot = c.compute(key, index, null, compoundOp, owner);
        if (newSlot == null) {
            return null;
        }
        var newMap = adding(owner, newSlot);
        var currentMap = SlotMapOwner.ThreadedAccess.checkAndReplaceMap(owner, this, newMap);
        if (currentMap != this) {
            return currentMap.compute(owner, key, index, c);
        }
        @SuppressWarnings("unchecked")
        var res = (S) newMap.dirtyQuery(newSlot.getName(), newSlot.getIndexOrHash());
        return res;
    }

    @Override
    public CompoundOperationMap<T> startCompoundOp(SlotMapOwner<T> owner, boolean forWriting) {
        @SuppressWarnings("unchecked")
        var newMap = new Unpopulated<T, O>((O) owner);
        var currentMap = SlotMapOwner.ThreadedAccess.checkAndReplaceMap(owner, this, newMap);
        return (currentMap == this ? newMap : currentMap).startCompoundOp(owner, forWriting);
    }

    @Override
    protected CompactSlotMap<T, O> replaceAddingDesc(
            SlotMapOwner<T> owner, SlotDescriptor<?, T, O> newDesc) {
        return singleEntryMap(owner, newDesc);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    protected CompactSlotMap<T, O> singleEntryMap(
            SlotMapOwner<T> owner, SlotDescriptor<?, T, O> newDesc) {
        CompactDescriptorMap<T, O> newDescs = CompactDescriptorMap.getMap((SlotDescriptor) newDesc);
        if (newDesc.requiredStorage() == 0) {
            return new ThreadSafeRegularCompactSlotMap<>(
                    newDescs, (O) owner, ScriptRuntime.emptyArgs, new StampedLock());
        }
        return new ThreadSafeSingleEntryCompactSlotMap<>(
                newDescs, (O) owner, null, null, null, new StampedLock());
    }

    @Override
    @SuppressWarnings("unchecked")
    CompactSlotMap<T, O> addingFirst(
            SlotMapOwner<T> owner, CompactDescriptorMap<T, O> newDescs, int offset, Object value) {
        assert offset == 0;
        return new ThreadSafeSingleEntryCompactSlotMap<>(
                newDescs, (O) owner, value, null, null, new StampedLock());
    }

    @Override
    public boolean isEmpty() {
        return true;
    }

    @Override
    public boolean isEmptyWithLock() {
        return true;
    }

    @Override
    public int size() {
        return 0;
    }

    @Override
    public int dirtySize() {
        return 0;
    }

    @Override
    public int sizeWithLock() {
        return 0;
    }

    @Override
    boolean has(Object key, int index) {
        return false;
    }

    @Override
    public Slot<?, T, ?> query(Object key, int index) {
        return null;
    }

    @Override
    public Slot<?, T, ?> queryWithLock(Object key, int index) {
        return null;
    }

    @Override
    Slot<?, T, ?> dirtyQuery(Object key, int index) {
        return null;
    }

    @Override
    public Object queryValue(T start, Object key, int index) {
        return NOT_FOUND;
    }

    @Override
    public Object getAtOffset(T start, int offset, String name) {
        throw new ArrayIndexOutOfBoundsException(offset);
    }

    @Override
    public void putAtOffset(T start, T owner, int offset, String name, Object value) {
        throw new ArrayIndexOutOfBoundsException(offset);
    }

    @Override
    Object[] valuesCopy(int size) {
        return new Object[size];
    }

    @Override
    public Iterator<Slot<?, T, ?>> iterator() {
        return Collections.emptyIterator();
    }

    @Override
    public void debugPrint() {
        System.err.println("Empty thread safe compact map");
    }

    @Override
    public void writeMap(ObjectOutputStream out) throws IOException {
        out.writeBoolean(true);
        out.writeInt(0);
    }

    @Override
    public SlotMap<T> copyMap(SlotMapOwner<T> newOwner) {
        return this;
    }

    @Override
    protected ThreadSafeCompactSlotMap<T, O> copyMap(
            CompactDescriptorMap<T, O> descriptors, O owner, Object[] values) {
        return new ThreadSafeRegularCompactSlotMap<>(descriptors, owner, values, new StampedLock());
    }

    /**
     * The map a compound operation on the shared empty map installs, so it can take a lock. Its
     * first slot gives a single entry map sharing the lock, which the operation may hold. Maps
     * emptied by removal are never of this class.
     */
    static final class Unpopulated<T extends PropHolder<T>, O extends SlotMapOwner<T>>
            extends ThreadSafeRegularCompactSlotMap<T, O> {

        Unpopulated(O owner) {
            super(owner);
        }

        @Override
        @SuppressWarnings("unchecked")
        protected CompactSlotMap<T, O> singleEntryMap(
                SlotMapOwner<T> owner, SlotDescriptor<?, T, O> newDesc) {
            return new ThreadSafeSingleEntryCompactSlotMap<>(
                    SingleEntryCompactSlotMap.descriptorsFor(newDesc),
                    (O) owner,
                    null,
                    null,
                    null,
                    getLock());
        }
    }
}
