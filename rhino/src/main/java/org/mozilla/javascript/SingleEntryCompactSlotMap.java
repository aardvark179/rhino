package org.mozilla.javascript;

import static org.mozilla.javascript.UniqueTag.NOT_FOUND;

import java.io.IOException;
import java.io.ObjectOutputStream;

/**
 * A map holding exactly one slot, whose values are kept in fields rather than a values array. Its
 * descriptors are a single entry descriptor map, so the slot is always at offset 0. Adding a slot
 * builds a regular map, and removing the slot installs the shared empty map.
 */
final class SingleEntryCompactSlotMap<T extends PropHolder<T>, O extends SlotMapOwner<T>>
        extends CompactSlotMap<T, O> {

    private final DescriptorHolder<T, O> holder;
    private Object v0;
    private Object v1;
    private Object v2;

    SingleEntryCompactSlotMap(
            CompactDescriptorMap<T, O> descriptors, O owner, Object v0, Object v1, Object v2) {
        super(descriptors, owner, null);
        assert descriptors.size() == 1 && !descriptors.isPrivate();
        this.holder = descriptors.getFirst();
        assert holder.getOffset() == 0;
        this.v0 = v0;
        this.v1 = v1;
        this.v2 = v2;
    }

    /** The holder if it is for key or index, matching as {@link CompactDescriptorMap#query}. */
    static <T extends PropHolder<T>, O extends SlotMapOwner<T>> DescriptorHolder<T, O> match(
            DescriptorHolder<T, O> holder, Object key, int index) {
        var desc = holder.descriptor;
        var name = desc.getName();
        if (key == name) {
            return key != null || index == desc.getIndexOrHash() ? holder : null;
        }
        if (key == null || name == null) {
            return null;
        }
        return key.hashCode() == desc.getIndexOrHash() && key.equals(name) ? holder : null;
    }

    /** The values of a single entry map with the given storage, laid out in an array. */
    static Object[] valuesArray(int length, int storage, Object v0, Object v1, Object v2) {
        var values = new Object[length];
        for (int i = 0; i < Math.min(storage, length); i++) {
            values[i] = valueAt(i, v0, v1, v2);
        }
        return values;
    }

    static Object valueAt(int offset, Object v0, Object v1, Object v2) {
        switch (offset) {
            case 0:
                return v0;
            case 1:
                return v1;
            case 2:
                return v2;
            default:
                throw new ArrayIndexOutOfBoundsException(offset);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static <T extends PropHolder<T>, O extends SlotMapOwner<T>>
            CompactDescriptorMap<T, O> descriptorsFor(SlotDescriptor<?, T, O> desc) {
        return CompactDescriptorMap.getMap((SlotDescriptor) desc);
    }

    @Override
    public boolean isEmpty() {
        return false;
    }

    @Override
    public int size() {
        return 1;
    }

    @Override
    boolean has(Object key, int index) {
        return match(holder, key, index) != null;
    }

    @Override
    DescriptorHolder<T, O> queryHolder(Object key, int index) {
        return match(holder, key, index);
    }

    @Override
    public Slot<?, T, ?> query(Object key, int index) {
        return dirtyQuery(key, index);
    }

    @Override
    Slot<?, T, ?> dirtyQuery(Object key, int index) {
        var h = match(holder, key, index);
        return h == null ? null : new EphemeralSlot<>(h, this);
    }

    @Override
    public Object queryValue(T start, Object key, int index) {
        var h = match(holder, key, index);
        return h == null ? NOT_FOUND : h.getDescriptor().getValue(this, h, start);
    }

    @Override
    public Slot<?, T, ?> modify(SlotMapOwner<T> owner, Object key, int index, int attributes) {
        var h = match(holder, key, index);
        if (h != null) {
            return new EphemeralSlot<>(h, this);
        }
        return super.modify(owner, key, index, attributes);
    }

    @Override
    public Object getAtOffset(T start, int offset, String name) {
        return valueAt(offset, v0, v1, v2);
    }

    @Override
    public void putAtOffset(T start, T owner, int offset, String name, Object value) {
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
        return valuesArray(
                Math.max(newDescs.getStorageSize(), INITIAL_VALUES_SIZE),
                holder.descriptor.requiredStorage(),
                v0,
                v1,
                v2);
    }

    @Override
    Object[] valuesCopy(int size) {
        return valuesArray(size, holder.descriptor.requiredStorage(), v0, v1, v2);
    }

    @Override
    @SuppressWarnings("unchecked")
    CompactSlotMap<T, O> replaceRemovingDesc(SlotDescriptor<?, T, O> desc) {
        return (CompactSlotMap<T, O>) SlotMapOwner.EMPTY_SLOT_MAP;
    }

    @Override
    @SuppressWarnings("unchecked")
    CompactSlotMap<T, O> replaceReplacingDesc(
            SlotDescriptor<?, T, O> desc, SlotDescriptor<?, T, O> newDesc) {
        int storage = newDesc.requiredStorage();
        return new SingleEntryCompactSlotMap<>(
                descriptorsFor(newDesc),
                (O) getOwner(),
                storage > 0 ? v0 : null,
                storage == 3 ? v1 : null,
                storage == 3 ? v2 : null);
    }

    @Override
    public void debugPrint() {
        System.err.println("Single entry compact map:");
        System.err.printf(
                "    %s, %d : 0 = %s\n",
                holder.descriptor.getName(), holder.descriptor.getIndexOrHash(), v0);
    }

    @Override
    public void writeMap(ObjectOutputStream out) throws IOException {
        writeSingle(out, holder.descriptor, v0, v1, v2);
    }

    static void writeSingle(
            ObjectOutputStream out, SlotDescriptor<?, ?, ?> desc, Object v0, Object v1, Object v2)
            throws IOException {
        out.writeBoolean(true);
        out.writeInt(1);
        out.writeObject(desc);
        for (int i = 0; i < desc.requiredStorage(); i++) {
            if (desc.isValueSerializable(i)) {
                out.writeObject(valueAt(i, v0, v1, v2));
            }
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public SlotMap<T> copyMap(SlotMapOwner<T> newOwner) {
        return new SingleEntryCompactSlotMap<>(getDescriptors(), (O) newOwner, v0, v1, v2);
    }
}
