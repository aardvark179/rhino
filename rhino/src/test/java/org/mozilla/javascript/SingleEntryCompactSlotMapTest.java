package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mozilla.javascript.testutils.Utils;

class SingleEntryCompactSlotMapTest {

    private Context cx;
    private TopLevel top;

    private static class TestObject extends ScriptableObject {
        @Override
        public String getClassName() {
            return "test";
        }
    }

    private void enter(boolean threadSafe) {
        var factory =
                threadSafe
                        ? Utils.contextFactoryWithFeatures(
                                Context.FEATURE_JAVA_SERIALIZATION,
                                Context.FEATURE_THREAD_SAFE_OBJECTS)
                        : Utils.contextFactoryWithFeatures(Context.FEATURE_JAVA_SERIALIZATION);
        cx = factory.enterContext();
        cx.setLanguageVersion(Context.VERSION_ES6);
        top = (TopLevel) cx.initStandardObjects();
    }

    @AfterEach
    void exit() {
        if (cx != null) {
            cx.close();
        }
    }

    private Object eval(String source) {
        return cx.evaluateString(top, source, "test", 1, null);
    }

    private static Class<?> singleClass(boolean threadSafe) {
        return threadSafe
                ? ThreadSafeSingleEntryCompactSlotMap.class
                : SingleEntryCompactSlotMap.class;
    }

    private static Class<?> regularClass(boolean threadSafe) {
        return threadSafe ? ThreadSafeRegularCompactSlotMap.class : RegularCompactSlotMap.class;
    }

    @SuppressWarnings("unchecked")
    private static CompactSlotMap<Scriptable, ScriptableObject> mapOf(Object obj) {
        return (CompactSlotMap<Scriptable, ScriptableObject>) ((ScriptableObject) obj).getMap();
    }

    private TestObject withX(Object value) {
        var obj = new TestObject();
        obj.put("x", obj, value);
        return obj;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void addingToEmptyGivesSingleEntryMap(boolean threadSafe) {
        enter(threadSafe);
        var obj = withX(1);
        var map = mapOf(obj);
        assertEquals(singleClass(threadSafe), map.getClass());
        assertNull(map.getValues());
        assertFalse(map.isEmpty());
        assertEquals(1, map.size());
        assertEquals(1, obj.get("x", obj));
        assertEquals(1, map.valueAt(0));
        assertTrue(map.has("x", 0));
        assertNotNull(map.queryHolder("x", 0));
        assertSame(map.getDescriptors().getFirst(), map.queryHolder("x", 0));
        assertArrayEquals(new Object[] {1, null}, map.valuesCopy(2));
        var it = map.iterator();
        assertTrue(it.hasNext());
        assertEquals("x", it.next().getName());
        assertFalse(it.hasNext());

        map.setValueAt(0, 2);
        assertEquals(2, obj.get("x", obj));
        assertThrows(IndexOutOfBoundsException.class, () -> map.valueAt(3));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void queriesMatchOnlyTheKey(boolean threadSafe) {
        enter(threadSafe);
        var obj = withX(1);
        var map = mapOf(obj);
        assertNotNull(map.query(new String("x"), 0));
        assertNull(map.query("y", 0));
        assertNull(map.query(null, 0));
        assertEquals(UniqueTag.NOT_FOUND, map.queryValue(obj, "y", 0));

        // "Aa" and "BB" have the same hash code.
        var hashed = new TestObject();
        hashed.put("Aa", hashed, 1);
        assertEquals(singleClass(threadSafe), hashed.getMap().getClass());
        assertNull(hashed.getMap().query("BB", 0));
        assertNotNull(hashed.getMap().query("Aa", 0));

        var indexed = new TestObject();
        indexed.put(3, indexed, "three");
        var imap = mapOf(indexed);
        assertEquals(singleClass(threadSafe), imap.getClass());
        assertEquals("three", indexed.get(3, indexed));
        assertNull(imap.query(null, 4));
        assertNull(imap.query("3", 0));
        assertFalse(indexed.has(4, indexed));

        var symbol = new TestObject();
        symbol.put(SymbolKey.ITERATOR, symbol, "it");
        assertEquals(singleClass(threadSafe), symbol.getMap().getClass());
        assertEquals("it", symbol.get(SymbolKey.ITERATOR, symbol));
        assertFalse(symbol.has(SymbolKey.TO_STRING_TAG, symbol));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void addingSecondSlotGivesRegularMap(boolean threadSafe) {
        enter(threadSafe);
        var obj = withX(1);
        var single = mapOf(obj);
        obj.put("y", obj, 2);
        var map = mapOf(obj);
        assertEquals(regularClass(threadSafe), map.getClass());
        assertNotNull(map.getValues());
        assertSame(
                single.getDescriptors().adding(map.getDescriptors().query("y", 0).descriptor),
                map.getDescriptors());
        assertEquals(1, obj.get("x", obj));
        assertEquals(2, obj.get("y", obj));
        if (threadSafe) {
            assertSame(
                    ((ThreadSafeCompactSlotMap<?, ?>) single).getLock(),
                    ((ThreadSafeCompactSlotMap<?, ?>) map).getLock());
        }
        obj.delete("y");
        obj.delete("x");
        assertEquals(regularClass(threadSafe), obj.getMap().getClass());
        assertTrue(obj.getMap().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void slotHeldAcrossGrowth(boolean threadSafe) {
        enter(threadSafe);
        var obj = withX(1);
        var slot = obj.getMap().query("x", 0);
        slot.setValue(2, obj, obj);
        obj.put("y", obj, 3);
        assertEquals(regularClass(threadSafe), obj.getMap().getClass());
        assertEquals(2, slot.getValue(obj));
        assertEquals(2, obj.get("x", obj));
        var current = obj.getMap().query("x", 0);
        current.setValue(4, obj, obj);
        assertEquals(4, obj.get("x", obj));
        assertEquals(3, obj.get("y", obj));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void removingTheSlot(boolean threadSafe) {
        enter(threadSafe);
        var obj = withX(1);
        var single = mapOf(obj);
        assertTrue(obj.delete("x"));
        assertFalse(obj.has("x", obj));
        assertTrue(obj.getMap().isEmpty());
        if (threadSafe) {
            // Deleting runs as a compound operation, which keeps the lock.
            var map = (ThreadSafeCompactSlotMap<?, ?>) obj.getMap();
            assertEquals(ThreadSafeRegularCompactSlotMap.class, map.getClass());
            assertSame(((ThreadSafeCompactSlotMap<?, ?>) single).getLock(), map.getLock());
            assertFalse(map.getLock().isWriteLocked());
        } else {
            assertSame(SlotMapOwner.EMPTY_SLOT_MAP, obj.getMap());
        }
        obj.put("x", obj, 2);
        assertEquals(2, obj.get("x", obj));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @SuppressWarnings("unchecked")
    void removingOutsideACompoundOperationGivesSharedEmptyMap(boolean threadSafe) {
        enter(threadSafe);
        var obj = withX(1);
        var map = obj.getMap();
        try (var op = new CompoundOperationMap<>(obj)) {
            map.compute(obj, op, "x", 0, (k, i, s, m, o) -> null);
        }
        assertSame(
                threadSafe ? SlotMapOwner.THREAD_SAFE_EMPTY_SLOT_MAP : SlotMapOwner.EMPTY_SLOT_MAP,
                obj.getMap());
        if (threadSafe) {
            assertFalse(((ThreadSafeCompactSlotMap<?, ?>) map).getLock().isWriteLocked());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void replacingDataWithAccessorAndBack(boolean threadSafe) {
        enter(threadSafe);
        var obj = eval("var o = {}; o.x = 1; o");
        var map = mapOf(obj);
        assertEquals(singleClass(threadSafe), map.getClass());
        eval(
                "Object.defineProperty(o, 'x', {get: function() { return this.v; },"
                        + " set: function(v) { this.v = v * 2; }, configurable: true})");
        // The setter adds a second property.
        var accessorMap = mapOf(obj);
        assertEquals(singleClass(threadSafe), accessorMap.getClass());
        assertEquals(3, accessorMap.getDescriptors().getStorageSize());
        assertNotNull(accessorMap.getInValues2(accessorMap.queryHolder("x", 0)));
        if (threadSafe) {
            assertSame(
                    ((ThreadSafeCompactSlotMap<?, ?>) map).getLock(),
                    ((ThreadSafeCompactSlotMap<?, ?>) accessorMap).getLock());
        }
        assertEquals(6, ((Number) eval("o.x = 3; o.x")).intValue());
        assertEquals(regularClass(threadSafe), mapOf(obj).getClass());

        var data = eval("var p = {}; p.x = 1; p");
        eval("Object.defineProperty(p, 'x', {get: function() { return 5; }, configurable: true})");
        assertEquals(5, ((Number) eval("p.x")).intValue());
        eval("Object.defineProperty(p, 'x', {value: 7, writable: true})");
        var dataMap = mapOf(data);
        assertEquals(singleClass(threadSafe), dataMap.getClass());
        assertEquals(1, dataMap.getDescriptors().getStorageSize());
        assertEquals(7, ((Number) eval("p.x")).intValue());
        assertEquals(8, ((Number) eval("p.x = 8; p.x")).intValue());
        assertEquals("[\"x\"]", eval("JSON.stringify(Object.getOwnPropertyNames(p))").toString());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void changingAttributesKeepsValue(boolean threadSafe) {
        enter(threadSafe);
        var obj = withX("v");
        obj.setAttributes("x", ScriptableObject.READONLY);
        assertEquals(singleClass(threadSafe), obj.getMap().getClass());
        assertEquals(ScriptableObject.READONLY, obj.getAttributes("x"));
        assertEquals("v", obj.get("x", obj));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void copyHasItsOwnValues(boolean threadSafe) {
        enter(threadSafe);
        var obj = withX(1);
        var other = new TestObject();
        var copy = mapOf(obj).copyMap(other);
        assertEquals(singleClass(threadSafe), copy.getClass());
        other.setMap(copy);
        other.put("x", other, 2);
        assertEquals(1, obj.get("x", obj));
        assertEquals(2, other.get("x", other));
        assertSame(other, ((CompactSlotMap<?, ?>) copy).getOwner());
        if (threadSafe) {
            assertNotSame(
                    ((ThreadSafeCompactSlotMap<?, ?>) obj.getMap()).getLock(),
                    ((ThreadSafeCompactSlotMap<?, ?>) copy).getLock());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void serialisationRoundTrip(boolean threadSafe) throws Exception {
        enter(threadSafe);
        var obj = withX("v");
        var bytes = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(bytes)) {
            obj.getMap().writeMap(out);
        }
        var read = new TestObject();
        try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            assertTrue(in.readBoolean());
            read.setMap(CompactSlotMap.readMap(in, read));
        }
        assertEquals(singleClass(threadSafe), read.getMap().getClass());
        assertEquals("v", read.get("x", read));
        read.put("y", read, "w");
        assertEquals("v", read.get("x", read));
        assertEquals(regularClass(threadSafe), read.getMap().getClass());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @SuppressWarnings("unchecked")
    void lazyValueAddingPropertiesIsStored(boolean threadSafe) {
        enter(threadSafe);
        var scope = new ScopeObject(top);
        new LazilyLoadedCtor<>(
                scope,
                "lazy",
                false,
                false,
                (Context lcx, VarScope s, boolean sealed) -> {
                    scope.put("other", scope, 1);
                    return "value";
                });
        assertEquals(singleClass(threadSafe), scope.getMap().getClass());
        assertEquals("value", scope.get("lazy", scope));
        var map = (CompactSlotMap<VarScope, ?>) scope.getMap();
        assertEquals(regularClass(threadSafe), map.getClass());
        assertEquals("value", map.getInValues((DescriptorHolder) map.queryHolder("lazy", 0)));
        assertEquals(1, scope.get("other", scope));
    }
}
