package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** Ensures that slot map promotion */
class SlotMapPromotionTest {
    @Test
    @SuppressWarnings("unchecked")
    public void promotionFromEmptyToCompact() {
        assertPromotes(
                () -> (SlotMap<Scriptable>) SlotMapOwner.EMPTY_SLOT_MAP,
                RegularCompactSlotMap.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void promotionFromThreadSafeEmptyToCompact() {
        assertPromotes(
                () -> (SlotMap<Scriptable>) SlotMapOwner.THREAD_SAFE_EMPTY_SLOT_MAP,
                ThreadSafeRegularCompactSlotMap.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void promotionFromSingleEntryToCompact() {
        assertPromotesThroughSingleEntry(
                (SlotMap<Scriptable>) SlotMapOwner.EMPTY_SLOT_MAP,
                SingleEntryCompactSlotMap.class,
                RegularCompactSlotMap.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void promotionFromThreadSafeSingleEntryToCompact() {
        assertPromotesThroughSingleEntry(
                (SlotMap<Scriptable>) SlotMapOwner.THREAD_SAFE_EMPTY_SLOT_MAP,
                ThreadSafeSingleEntryCompactSlotMap.class,
                ThreadSafeRegularCompactSlotMap.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void largeMapStaysCompact() {
        assertStaysCompact(
                (SlotMap<Scriptable>) SlotMapOwner.EMPTY_SLOT_MAP, RegularCompactSlotMap.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void largeThreadSafeMapStaysCompact() {
        assertStaysCompact(
                (SlotMap<Scriptable>) SlotMapOwner.THREAD_SAFE_EMPTY_SLOT_MAP,
                ThreadSafeRegularCompactSlotMap.class);
    }

    private void assertStaysCompact(SlotMap<Scriptable> initialMap, Class<?> expectedClass) {
        ScriptableObject obj = new TestScriptableObject();
        obj.setMap(initialMap);
        for (int i = 0; i <= CompactSlotMap.PRIVATE_DESCRIPTORS_SIZE; ++i) {
            obj.put("p" + i, obj, i);
        }

        assertEquals(expectedClass, obj.getMap().getClass());
        assertTrue(((CompactSlotMap<?, ?>) obj.getMap()).getDescriptors().isPrivate());
    }

    private void assertPromotes(
            Supplier<SlotMap<Scriptable>> slotMapSupplier, Class<?> expectedClass) {
        ScriptableObject obj = new TestScriptableObject();
        obj.setMap(slotMapSupplier.get());

        // Add two slots to ensure the promotion past a single entry map
        obj.put("xxx", obj, "one more property");
        obj.put("yyy", obj, "another property");

        assertEquals(expectedClass, obj.getMap().getClass());
    }

    private void assertPromotesThroughSingleEntry(
            SlotMap<Scriptable> initialMap, Class<?> singleClass, Class<?> expectedClass) {
        ScriptableObject obj = new TestScriptableObject();
        obj.setMap(initialMap);
        obj.put("xxx", obj, "one more property");
        assertEquals(singleClass, obj.getMap().getClass());
        obj.put("yyy", obj, "another property");
        assertEquals(expectedClass, obj.getMap().getClass());
        assertEquals("one more property", obj.get("xxx", obj));
        assertEquals("another property", obj.get("yyy", obj));

        // Removing back down to one entry does not demote the map.
        obj.delete("yyy");
        assertEquals(expectedClass, obj.getMap().getClass());
        obj.delete("xxx");
        assertEquals(expectedClass, obj.getMap().getClass());
    }

    private static class TestScriptableObject extends ScriptableObject {
        public String getClassName() {
            return "foo";
        }
    }
}
