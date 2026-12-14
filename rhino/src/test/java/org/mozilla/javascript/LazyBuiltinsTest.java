package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;
import org.mozilla.javascript.testutils.Utils;

class LazyBuiltinsTest {

    @Test
    void generatorFunctionIgnoresReplacedGlobalFunction() {
        Utils.assertWithAllModes_ES6(
                true,
                "var FP = Function.prototype;\n"
                        + "Function = null;\n"
                        + "Object.getPrototypeOf(Object.getPrototypeOf(function*(){})) === FP");
    }

    @Test
    void lazyBuiltinsAreNotInitializedByInitStandardObjects() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel scope = cx.initStandardObjects();
            for (String name : new String[] {"Map", "Set", "Promise", "Proxy", "Int8Array"}) {
                assertInstanceOf(LazilyLoadedCtor.class, rawGlobalValue(scope, name), name);
            }
        }
    }

    @Test
    void cachedBuiltinSurvivesReplacedGlobal() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel scope = cx.initStandardObjects();
            cx.evaluateString(scope, "Map = null;", "test", 1, null);

            Function map = TopLevel.getBuiltinCtor(cx, scope, TopLevel.Builtins.Map);
            assertEquals("Map", ((BaseFunction) map).getFunctionName());
            assertEquals(null, ScriptableObject.getProperty(scope, "Map"));
        }
    }

    @Test
    void globalAndCacheShareOneConstructor() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel scope = cx.initStandardObjects();
            Function cached = TopLevel.getBuiltinCtor(cx, scope, TopLevel.Builtins.Set);
            assertSame(cached, ScriptableObject.getProperty(scope, "Set"));

            scope = cx.initStandardObjects();
            Object global = ScriptableObject.getProperty(scope, "Set");
            assertSame(global, TopLevel.getBuiltinCtor(cx, scope, TopLevel.Builtins.Set));
        }
    }

    @Test
    void isolateSharesLazyBuiltins() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel parent = cx.initStandardObjects();
            TopLevel isolate = TopLevel.createIsolate(parent);
            Function fromIsolate = TopLevel.getBuiltinCtor(cx, isolate, TopLevel.Builtins.WeakMap);
            assertSame(fromIsolate, TopLevel.getBuiltinCtor(cx, parent, TopLevel.Builtins.WeakMap));
            assertSame(fromIsolate, ScriptableObject.getProperty(parent, "WeakMap"));
        }
    }

    @Test
    void sealedScopeResolvesGeneratorFunction() {
        Utils.runWithAllModes(
                cx -> {
                    cx.setLanguageVersion(Context.VERSION_ES6);
                    TopLevel scope = cx.initStandardObjects(null, true);
                    Object result =
                            cx.evaluateString(
                                    scope,
                                    "Object.getPrototypeOf(function*(){}).constructor.name",
                                    "test",
                                    1,
                                    null);
                    assertEquals("GeneratorFunction", result);
                    return null;
                });
    }

    @Test
    void cacheBuiltinsDoesNotInitializeInheritedBuiltins() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel shared = cx.initStandardObjects();
            TopLevel child = new TopLevel();
            child.getGlobalThis().setPrototype(shared.getGlobalThis());
            child.cacheBuiltins(false);

            assertInstanceOf(LazilyLoadedCtor.class, rawGlobalValue(shared, "Map"));
            Function map = TopLevel.getBuiltinCtor(cx, child, TopLevel.Builtins.Map);
            assertSame(map, ScriptableObject.getProperty(shared, "Map"));
            assertSame(
                    TopLevel.getBuiltinCtor(cx, shared, TopLevel.Builtins.Array),
                    TopLevel.getBuiltinCtor(cx, child, TopLevel.Builtins.Array));
        }
    }

    private static Object rawGlobalValue(TopLevel scope, String name) {
        return scope.getGlobalThis().getMap().query(name, 0).value;
    }
}
