package org.mozilla.javascript;

/** A compact slot map holding its values in an array laid out by its descriptors. */
final class RegularCompactSlotMap<T extends PropHolder<T>, O extends SlotMapOwner<T>>
        extends CompactSlotMap<T, O> {

    private final Object[] values;

    RegularCompactSlotMap(O owner) {
        this(owner, 0);
    }

    RegularCompactSlotMap(O owner, int capacity) {
        super(new CompactDescriptorMap.Builder<T, O>().build(), owner);
        this.values = new Object[capacity];
    }

    RegularCompactSlotMap(VarScope scope, CompactDescriptorMap<T, O> descriptors, O owner) {
        super(descriptors, owner);
        this.values = new Object[descriptors.getStorageSize()];
        populateValues(scope);
    }

    RegularCompactSlotMap(CompactDescriptorMap<T, O> descriptors, O owner, Object[] values) {
        super(descriptors, owner);
        this.values = values;
    }

    @Override
    Object[] getValues() {
        return values;
    }

    @Override
    @SuppressWarnings("unchecked")
    public SlotMap<T> copyMap(SlotMapOwner<T> newOwner) {
        return new RegularCompactSlotMap<>(copyDescriptors(), (O) newOwner, values.clone());
    }
}
