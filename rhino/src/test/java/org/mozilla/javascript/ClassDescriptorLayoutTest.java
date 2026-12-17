package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mozilla.javascript.ClassDescriptor.Destination.CTOR;
import static org.mozilla.javascript.ClassDescriptor.Destination.PROTO;

import org.junit.jupiter.api.Test;

class ClassDescriptorLayoutTest {

    private static final ClassSpec<NativeObject> SPEC =
            new ClassDescriptor.Builder<NativeObject>("Test", 0, (cx, f, nt, s, t, a) -> null)
                    .withMethod(CTOR, "make", 0, (cx, f, nt, s, t, a) -> null)
                    .withMethod(PROTO, "first", 0, (cx, f, nt, s, t, a) -> null)
                    .withMethod(PROTO, "second", 2, (cx, f, nt, s, t, a) -> null)
                    .withProp(
                            PROTO,
                            "size",
                            (ScriptableObject.LambdaGetterFunction) o -> 3,
                            null,
                            ScriptableObject.DONTENUM)
                    .withProp(PROTO, "again", ClassDescriptor.Builder.alias("first", 0))
                    .withProp(PROTO, "answer", ClassDescriptor.Builder.value(42))
                    .buildSpec();

    private static String describe(Context cx, VarScope scope, Object obj) {
        var fn =
                (Function)
                        cx.evaluateString(
                                scope,
                                "(function(o) { return Reflect.ownKeys(o).map(function(k) {\n"
                                        + "  var d = Object.getOwnPropertyDescriptor(o, k);\n"
                                        + "  return k + ':' + d.enumerable + d.writable"
                                        + " + (typeof d.value === 'function' ? d.value.length : '')\n"
                                        + "      + (d.get ? 'get' : '');\n"
                                        + "}).join() })",
                                "t",
                                1,
                                null);
        return (String) fn.call(cx, scope, null, new Object[] {obj});
    }

    @Test
    void prototypesFromTheSameTemplateShareTheirMap() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            var scope = cx.initStandardObjects();
            var ic = new InitContext(cx, ContextBuilder.from(cx, false).build(), false);
            var proto1 = new NativeObject();
            var proto2 = new NativeObject();
            ic.resolve(SPEC).buildConstructor(ic, scope, proto1);
            ic.resolve(SPEC).buildConstructor(ic, scope, proto2);
            assertSame(
                    ((CompactSlotMap<?, ?>) proto1.getMap()).getDescriptors(),
                    ((CompactSlotMap<?, ?>) proto2.getMap()).getDescriptors());
            assertEquals(
                    "constructor:falsetrue0,first:falsetrue0,second:falsetrue2,size:falseundefinedget,"
                            + "again:truetrue0,answer:falsefalse",
                    describe(cx, scope, proto1));
            assertEquals(3, proto1.get("size", proto1));
            assertSame(proto1.get("first", proto1), proto1.get("again", proto1));
            assertEquals(42, proto1.get("answer", proto1));
        }
    }

    @Test
    void prototypeWhichAlreadyHasAMemberGetsTheSameMembers() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            var scope = cx.initStandardObjects();
            var ic = new InitContext(cx, ContextBuilder.from(cx, false).build(), false);
            var proto = new NativeObject();
            proto.put("second", proto, "old");
            var ctor = ic.resolve(SPEC).buildConstructor(ic, scope, proto);
            assertTrue(proto.get("second", proto) instanceof JSFunction);
            assertEquals(
                    "second:falsetrue2,constructor:falsetrue0,first:falsetrue0,size:falseundefinedget,"
                            + "again:truetrue0,answer:falsefalse",
                    describe(cx, scope, proto));
            assertTrue(describe(cx, scope, ctor).contains("make:falsetrue0"));
            assertSame(proto.get("first", proto), proto.get("again", proto));
        }
    }

    @Test
    void builtInAliasesAreTheSameFunction() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            var scope = cx.initStandardObjects();
            assertEquals(
                    true,
                    cx.evaluateString(
                            scope,
                            "String.prototype.trimLeft === String.prototype.trimStart"
                                    + " && Math.PI === 3.141592653589793",
                            "t",
                            1,
                            null));
        }
    }
}
