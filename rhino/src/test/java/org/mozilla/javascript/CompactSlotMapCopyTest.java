package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.function.Function;
import org.junit.jupiter.api.Test;

class CompactSlotMapCopyTest {

    @Test
    public void copyIsIndependentOfOriginal() {
        assertCopyIsIndependent(RegularCompactSlotMap::new, RegularCompactSlotMap.class);
    }

    @Test
    public void threadSafeCopyIsIndependentOfOriginal() {
        assertCopyIsIndependent(
                ThreadSafeRegularCompactSlotMap::new, ThreadSafeRegularCompactSlotMap.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void singleEntryCopyIsIndependentOfOriginal() {
        assertSingleEntryCopyIsIndependent(
                (SlotMap<Scriptable>) SlotMapOwner.EMPTY_SLOT_MAP, SingleEntryCompactSlotMap.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void threadSafeSingleEntryCopyIsIndependentOfOriginal() {
        assertSingleEntryCopyIsIndependent(
                (SlotMap<Scriptable>) SlotMapOwner.THREAD_SAFE_EMPTY_SLOT_MAP,
                ThreadSafeSingleEntryCompactSlotMap.class);
    }

    private static void assertSingleEntryCopyIsIndependent(
            SlotMap<Scriptable> empty, Class<?> expectedClass) {
        var original = new TestScriptableObject();
        original.setMap(empty);
        original.put("a", original, 1);
        assertEquals(expectedClass, original.getMap().getClass());

        var copy = new TestScriptableObject();
        copy.setMap(original.getMap().copyMap(copy));
        assertEquals(expectedClass, copy.getMap().getClass());

        var originalMap = original.getMap();
        copy.put("a", copy, 10);
        assertEquals(1, original.get("a", original));
        assertEquals(10, copy.get("a", copy));

        copy.put("b", copy, 2);
        copy.delete("a");
        assertSame(originalMap, original.getMap());
        assertEquals(1, original.get("a", original));
        assertFalse(original.has("b", original));
        assertFalse(copy.has("a", copy));
        assertEquals(2, copy.get("b", copy));
    }

    private static void assertCopyIsIndependent(
            Function<ScriptableObject, SlotMap<Scriptable>> mapFactory, Class<?> expectedClass) {
        var original = new TestScriptableObject();
        original.setMap(mapFactory.apply(original));
        original.put("a", original, 1);
        original.put("b", original, 2);

        var copy = new TestScriptableObject();
        copy.setMap(original.getMap().copyMap(copy));
        assertInstanceOf(expectedClass, copy.getMap());

        var originalMap = original.getMap();
        copy.put("a", copy, 10);
        copy.put("c", copy, 3);
        copy.delete("b");

        assertSame(originalMap, original.getMap());
        assertNotSame(originalMap, copy.getMap());
        assertEquals(1, original.get("a", original));
        assertEquals(2, original.get("b", original));
        assertFalse(original.has("c", original));

        assertEquals(10, copy.get("a", copy));
        assertFalse(copy.has("b", copy));
        assertEquals(3, copy.get("c", copy));
    }

    private static class TestScriptableObject extends ScriptableObject {
        @Override
        public String getClassName() {
            return "foo";
        }
    }
}
