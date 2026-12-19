package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class EmptyCompactSlotMapTest {

    private static class TestObject extends ScriptableObject {
        @Override
        public String getClassName() {
            return "test";
        }
    }

    @SuppressWarnings("unchecked")
    static Stream<SlotMap<Scriptable>> emptyMaps() {
        return Stream.of(
                (SlotMap<Scriptable>) SlotMapOwner.EMPTY_SLOT_MAP,
                (SlotMap<Scriptable>) SlotMapOwner.THREAD_SAFE_EMPTY_SLOT_MAP);
    }

    @ParameterizedTest
    @MethodSource("emptyMaps")
    void queriesFindNothing(SlotMap<Scriptable> map) {
        var compact = (CompactSlotMap<?, ?>) map;
        assertNull(compact.getValues());
        assertTrue(map.isEmpty());
        assertEquals(0, map.size());
        assertNull(map.query("a", 0));
        assertEquals(UniqueTag.NOT_FOUND, map.queryValue(null, "a", 0));
        assertFalse(compact.has("a", 0));
        assertNull(compact.dirtyQuery("a", 0));
        assertNull(compact.queryHolder("a", 0));
        assertFalse(map.iterator().hasNext());
        assertArrayEquals(new Object[3], compact.valuesCopy(3));
        assertThrows(IndexOutOfBoundsException.class, () -> compact.valueAt(0));
    }

    @ParameterizedTest
    @MethodSource("emptyMaps")
    void copyIsShared(SlotMap<Scriptable> map) {
        assertSame(map, map.copyMap(new TestObject()));
    }

    @ParameterizedTest
    @MethodSource("emptyMaps")
    void addingInstallsMapWithItsOwnValues(SlotMap<Scriptable> map) {
        var a = new TestObject();
        var b = new TestObject();
        a.setMap(map);
        b.setMap(map);
        a.put("x", a, 1);
        b.put("x", b, 2);
        assertTrue(map.isEmpty());
        var mapA = (CompactSlotMap<?, ?>) a.getMap();
        var mapB = (CompactSlotMap<?, ?>) b.getMap();
        assertEquals(
                map instanceof LockAwareSlotMap
                        ? ThreadSafeCompactSlotMap.class
                        : CompactSlotMap.class,
                mapA.getClass());
        assertSame(mapA.getDescriptors(), mapB.getDescriptors());
        assertNotSame(mapA.getValues(), mapB.getValues());
        assertSame(a, mapA.getOwner());
        assertEquals(1, a.get("x", a));
        assertEquals(2, b.get("x", b));
    }

    @ParameterizedTest
    @MethodSource("emptyMaps")
    void addingFirstAtOffset(SlotMap<Scriptable> map) {
        var a = new TestObject();
        a.setMap(map);
        @SuppressWarnings({"unchecked", "rawtypes"})
        CompactDescriptorMap<Scriptable, ScriptableObject> descs =
                CompactDescriptorMap.getMap(
                        (SlotDescriptor)
                                new SimpleDescriptor<Scriptable, ScriptableObject>(
                                        "x", 0, (short) 0));
        @SuppressWarnings("unchecked")
        var empty = (CompactSlotMap<Scriptable, ScriptableObject>) map;
        var newMap = empty.addingFirst(a, descs, 0, "v");
        a.setMap(newMap);
        assertEquals("v", a.get("x", a));
        assertNull(empty.getValues());
    }

    @ParameterizedTest
    @MethodSource("emptyMaps")
    void serialisesAsEmptyCompactMap(SlotMap<Scriptable> map) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(bytes)) {
            map.writeMap(out);
        }
        try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            assertTrue(in.readBoolean());
            var read = CompactSlotMap.readMap(in, new TestObject());
            assertTrue(read.isEmpty());
        }
    }
}
