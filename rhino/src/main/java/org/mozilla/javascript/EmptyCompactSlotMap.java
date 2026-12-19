package org.mozilla.javascript;

import static org.mozilla.javascript.UniqueTag.NOT_FOUND;

import java.io.IOException;
import java.io.ObjectOutputStream;
import java.util.Collections;
import java.util.Iterator;

/**
 * A map with no slots which may be shared between owners. It has no values array. Adding a slot
 * installs a new map, using a cached single entry descriptor map, on the owner passed to the
 * operation.
 */
final class EmptyCompactSlotMap<T extends PropHolder<T>, O extends SlotMapOwner<T>>
        extends CompactSlotMap<T, O> {

    EmptyCompactSlotMap() {
        super(new CompactDescriptorMap.Builder<T, O>().build(), null, null);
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
            // Smaller than a single entry map, as the values array is shared.
            return new CompactSlotMap<>(newDescs, (O) owner, ScriptRuntime.emptyArgs);
        }
        return new SingleEntryCompactSlotMap<>(newDescs, (O) owner, null, null, null);
    }

    @Override
    @SuppressWarnings("unchecked")
    CompactSlotMap<T, O> addingFirst(
            SlotMapOwner<T> owner, CompactDescriptorMap<T, O> newDescs, int offset, Object value) {
        assert offset == 0;
        return new SingleEntryCompactSlotMap<>(newDescs, (O) owner, value, null, null);
    }

    @Override
    public boolean isEmpty() {
        return true;
    }

    @Override
    public int size() {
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
    Slot<?, T, ?> dirtyQuery(Object key, int index) {
        return null;
    }

    @Override
    DescriptorHolder<T, O> queryHolder(Object key, int index) {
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
        System.err.println("Empty compact map");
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
}
