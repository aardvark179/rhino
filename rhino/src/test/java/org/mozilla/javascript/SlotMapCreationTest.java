package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mozilla.javascript.testutils.Utils;

/** Maps built afresh are empty, single entry, or regular maps according to their size. */
class SlotMapCreationTest {

    private Context cx;
    private TopLevel top;

    private static class TestObject extends ScriptableObject {
        @Override
        public String getClassName() {
            return "test";
        }
    }

    static Stream<Arguments> modes() {
        return Stream.of(
                Arguments.of(false, true),
                Arguments.of(false, false),
                Arguments.of(true, true),
                Arguments.of(true, false));
    }

    private void enter(boolean threadSafe, boolean interpreted) {
        var factory =
                threadSafe
                        ? Utils.contextFactoryWithFeatures(
                                Context.FEATURE_JAVA_SERIALIZATION,
                                Context.FEATURE_THREAD_SAFE_OBJECTS)
                        : Utils.contextFactoryWithFeatures(Context.FEATURE_JAVA_SERIALIZATION);
        cx = factory.enterContext();
        cx.setLanguageVersion(Context.VERSION_ES6);
        cx.setInterpretedMode(interpreted);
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

    private static SlotMap<?> mapOf(Object obj) {
        return ((SlotMapOwner<?>) obj).getMap();
    }

    private static CompactDescriptorMap<?, ?> descriptorsOf(Object obj) {
        return ((CompactSlotMap<?, ?>) mapOf(obj)).getDescriptors();
    }

    private static Object scopeOf(Object fn) {
        return ((BaseFunction) fn).getDeclarationScope();
    }

    private static Object call(Object fn) {
        var f = (Function) fn;
        return f.call(Context.getCurrentContext(), f.getParentScope(), f, new Object[0]);
    }

    private static Object element(Object array, int i) {
        var a = (Scriptable) array;
        return a.get(i, a);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void factoryChoosesMapBySize(boolean threadSafe) {
        enter(threadSafe, true);
        var owner = new TestObject();
        var x = new SimpleDescriptor<Scriptable, TestObject>("x", 0, (short) 0);
        var y = new SimpleDescriptor<Scriptable, TestObject>("y", 0, (short) 0);
        var none = new CompactDescriptorMap.Builder<Scriptable, TestObject>().build();
        Supplier<CompactDescriptorMap.Builder<Scriptable, TestObject>> one =
                () -> new CompactDescriptorMap.Builder<Scriptable, TestObject>().withDescriptor(x);
        var two =
                new CompactDescriptorMap.Builder<Scriptable, TestObject>()
                        .withDescriptor(x)
                        .withDescriptor(y);

        assertSame(
                threadSafe ? SlotMapOwner.THREAD_SAFE_EMPTY_SLOT_MAP : SlotMapOwner.EMPTY_SLOT_MAP,
                CompactSlotMap.create(none, owner, new Object[0], threadSafe));

        var single =
                CompactSlotMap.create(one.get().build(), owner, new Object[] {"v"}, threadSafe);
        assertEquals(singleClass(threadSafe), single.getClass());
        assertNull(single.getValues());
        owner.setMap(single);
        assertEquals("v", owner.get("x", owner));

        var regular =
                CompactSlotMap.create(two.build(), owner, new Object[] {"v", "w"}, threadSafe);
        assertEquals(regularClass(threadSafe), regular.getClass());

        var privateOne =
                CompactSlotMap.create(one.get().buildPrivate(), owner, new Object[1], threadSafe);
        assertEquals(regularClass(threadSafe), privateOne.getClass());

        var populated = CompactSlotMap.create(top, one.get().build(), owner, threadSafe);
        assertEquals(singleClass(threadSafe), populated.getClass());
        assertSame(
                threadSafe ? SlotMapOwner.THREAD_SAFE_EMPTY_SLOT_MAP : SlotMapOwner.EMPTY_SLOT_MAP,
                CompactSlotMap.create(top, none, owner, threadSafe));
    }

    @ParameterizedTest
    @MethodSource("modes")
    void objectLiteralWithOneProperty(boolean threadSafe, boolean interpreted) {
        enter(threadSafe, interpreted);
        var objs = eval("var r = []; for (var i = 0; i < 3; i++) { r.push({a: i}); } r");
        for (int i = 0; i < 3; i++) {
            assertEquals(singleClass(threadSafe), mapOf(element(objs, i)).getClass());
        }
        if (!threadSafe) {
            // Later literals are filled with the shape of the first.
            assertSame(descriptorsOf(element(objs, 0)), descriptorsOf(element(objs, 1)));
            assertSame(descriptorsOf(element(objs, 0)), descriptorsOf(element(objs, 2)));
        }
        assertEquals(
                "0,1,2,5,1",
                eval(
                        "function get(o) { return o.a; }\n"
                                + "function set(o, v) { o.a = v; }\n"
                                + "var out = [];\n"
                                + "for (var o of r) out.push(get(o));\n"
                                + "set(r[2], 5); out.push(get(r[2]));\n"
                                + "r[1].b = 1; out.push(get(r[1]));\n"
                                + "out.join()"));
        assertEquals(regularClass(threadSafe), mapOf(element(objs, 1)).getClass());
        assertEquals(1, ((Scriptable) element(objs, 1)).get("a", (Scriptable) element(objs, 1)));
    }

    @ParameterizedTest
    @MethodSource("modes")
    void inlineCachesSeeSecondPropertyAdded(boolean threadSafe, boolean interpreted) {
        enter(threadSafe, interpreted);
        assertEquals(
                "1,2,3,4,5,6|11,12,13,14,15,16|1,1,1",
                eval(
                        "function get(o) { return o.a; }\n"
                                + "function set(o, v) { o.a = v; }\n"
                                + "function add(o) { o.b = 1; }\n"
                                + "var os = [];\n"
                                + "for (var i = 1; i <= 6; i++) { var o = {}; o.a = i; os.push(o); }\n"
                                + "var got = os.map(get);\n"
                                + "for (var i = 0; i < 3; i++) add(os[i * 2]);\n"
                                + "os.forEach(function(o) { set(o, get(o) + 10); });\n"
                                + "got + '|' + os.map(get) + '|' + [os[0].b, os[2].b, os[4].b]"));
    }

    @ParameterizedTest
    @MethodSource("modes")
    void forLetLoopWithOneBinding(boolean threadSafe, boolean interpreted) {
        enter(threadSafe, interpreted);
        var fns =
                eval(
                        "var fs = [];\n"
                                + "for (let i = 0; i < 3; i++) { fs.push(function() { return i; }); }\n"
                                + "fs");
        for (int i = 0; i < 3; i++) {
            var fn = element(fns, i);
            assertEquals(singleClass(threadSafe), mapOf(scopeOf(fn)).getClass());
            assertEquals(i, ((Number) call(fn)).intValue());
        }
    }

    @ParameterizedTest
    @MethodSource("modes")
    void blockScopeWithOneBinding(boolean threadSafe, boolean interpreted) {
        enter(threadSafe, interpreted);
        var fns =
                eval(
                        "function mk(v) { { let y; y = v; return function() { y += 10; return y; }; } }\n"
                                + "[mk(1), mk(2), mk(3)]");
        for (int i = 0; i < 3; i++) {
            var fn = element(fns, i);
            assertEquals(singleClass(threadSafe), mapOf(scopeOf(fn)).getClass());
            assertEquals(i + 11, ((Number) call(fn)).intValue());
            assertEquals(i + 21, ((Number) call(fn)).intValue());
        }
        if (!threadSafe) {
            // Later scopes are entered with the shape of the first.
            assertSame(
                    descriptorsOf(scopeOf(element(fns, 0))),
                    descriptorsOf(scopeOf(element(fns, 2))));
        }
    }

    @ParameterizedTest
    @MethodSource("modes")
    void activationWithOneLocal(boolean threadSafe, boolean interpreted) {
        enter(threadSafe, interpreted);
        var fns =
                eval(
                        "function mk(x) { return function() { x = x * 2; return x; }; }\n"
                                + "[mk(1), mk(2), mk(3)]");
        for (int i = 0; i < 3; i++) {
            var fn = element(fns, i);
            var scope = scopeOf(fn);
            assertInstanceOf(NativeCall.class, scope);
            assertEquals(singleClass(threadSafe), mapOf(scope).getClass());
            assertEquals((i + 1) * 2, ((Number) call(fn)).intValue());
            assertEquals((i + 1) * 4, ((Number) call(fn)).intValue());
        }
    }

    @ParameterizedTest
    @MethodSource("modes")
    void activationWithOnlyArguments(boolean threadSafe, boolean interpreted) {
        enter(threadSafe, interpreted);
        var fn = eval("function mk() { return () => arguments[0]; }\n" + "mk(42)");
        var scope = scopeOf(fn);
        assertInstanceOf(NativeCall.class, scope);
        assertEquals(singleClass(threadSafe), mapOf(scope).getClass());
        assertEquals(42, ((Number) call(fn)).intValue());
    }

    @ParameterizedTest
    @MethodSource("modes")
    void stringWrapper(boolean threadSafe, boolean interpreted) {
        enter(threadSafe, interpreted);
        var str = eval("new String('abc')");
        assertEquals(singleClass(threadSafe), mapOf(str).getClass());
        assertEquals(3, ((Number) ((Scriptable) str).get("length", (Scriptable) str)).intValue());
        assertEquals("abc|x", eval("var s = new String('abc'); s.p = 'x'; s + '|' + s.p"));
    }

    @ParameterizedTest
    @MethodSource("modes")
    void firstPropertyWithoutStorageSharesEmptyValues(boolean threadSafe, boolean interpreted) {
        enter(threadSafe, interpreted);
        var arrays = eval("[[1, 2], [3]]");
        var first = mapOf(element(arrays, 0));
        var second = mapOf(element(arrays, 1));
        assertEquals(regularClass(threadSafe), first.getClass());
        assertEquals(0, ((CompactSlotMap<?, ?>) first).getValues().length);
        assertSame(
                ((CompactSlotMap<?, ?>) first).getValues(),
                ((CompactSlotMap<?, ?>) second).getValues());
        assertEquals("2,x", eval("var a = [1, 2]; a.p = 'x'; a.length + ',' + a.p"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void definingFirstPropertyGivesSingleEntryMap(boolean threadSafe) {
        enter(threadSafe, true);
        var obj = (Scriptable) eval("var o = {}; Object.defineProperty(o, 'a', {value: 1}); o");
        var single = mapOf(obj);
        assertEquals(singleClass(threadSafe), single.getClass());
        assertEquals(1, ((Number) obj.get("a", obj)).intValue());
        eval("Object.defineProperty(o, 'b', {value: 2})");
        var map = mapOf(obj);
        assertEquals(regularClass(threadSafe), map.getClass());
        assertEquals(1, ((Number) obj.get("a", obj)).intValue());
        assertEquals(2, ((Number) obj.get("b", obj)).intValue());
        if (threadSafe) {
            var lock = ((ThreadSafeCompactSlotMap<?, ?>) single).getLock();
            assertSame(lock, ((ThreadSafeCompactSlotMap<?, ?>) map).getLock());
            assertFalse(lock.isWriteLocked());
            assertFalse(lock.isReadLocked());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void readingEmptyMapGivesSharedEmptyMap(boolean threadSafe) throws Exception {
        enter(threadSafe, true);
        var obj = new TestObject();
        obj.put("x", obj, 1);
        obj.put("y", obj, 2);
        obj.delete("x");
        obj.delete("y");
        assertEquals(regularClass(threadSafe), obj.getMap().getClass());
        var bytes = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(bytes)) {
            obj.getMap().writeMap(out);
        }
        var read = new TestObject();
        try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            assertTrue(in.readBoolean());
            read.setMap(CompactSlotMap.readMap(in, read));
        }
        assertSame(
                threadSafe ? SlotMapOwner.THREAD_SAFE_EMPTY_SLOT_MAP : SlotMapOwner.EMPTY_SLOT_MAP,
                read.getMap());
        read.put("z", read, 3);
        assertEquals(singleClass(threadSafe), read.getMap().getClass());
        assertEquals(3, read.get("z", read));
    }
}
