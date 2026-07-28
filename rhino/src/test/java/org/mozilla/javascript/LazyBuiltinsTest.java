package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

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

    @Test
    void coreBuiltinsAreNotInitializedByInitStandardObjects() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel scope = cx.initStandardObjects();
            for (String name :
                    new String[] {
                        "Error",
                        "TypeError",
                        "CallSite",
                        "Array",
                        "String",
                        "Boolean",
                        "Number",
                        "Date",
                        "Script",
                        "Iterator",
                        "StopIteration",
                        "Continuation"
                    }) {
                assertInstanceOf(LazilyLoadedCtor.class, rawGlobalValue(scope, name), name);
            }
        }
    }

    @Test
    void sealedScopeResolvesCoreBuiltins() {
        Utils.runWithAllModes(
                cx -> {
                    cx.setLanguageVersion(Context.VERSION_ES6);
                    TopLevel scope = cx.initStandardObjects(null, true);
                    Object result =
                            cx.evaluateString(
                                    scope,
                                    "var r = [];\n"
                                            + "for (var c of 'ab') r.push(c);\n"
                                            + "try { null.x } catch (e) { r.push(e instanceof TypeError) }\n"
                                            + "r.push(new Date(0).getTime(), (1).toFixed(1), true.toString());\n"
                                            + "r.join()",
                                    "test",
                                    1,
                                    null);
                    assertEquals("a,b,true,0,1.0,true", result);
                    return null;
                });
    }

    @Test
    void cachedCoreBuiltinsSurviveReplacedGlobals() {
        Utils.assertWithAllModes_ES6(
                "Array,TypeError,true",
                "Array = null; TypeError = null; Error = null;\n"
                        + "var e; try { null.x } catch (x) { e = x }\n"
                        + "[[].constructor.name, e.name, Array === null && TypeError === null].join()");
    }

    @Test
    void generatorPrototypeIgnoresReplacedGlobalIterator() {
        Utils.assertWithAllModes_ES6(
                1,
                "Iterator = null; StopIteration = null; (function*(){ yield 1 })().next().value");
    }

    @Test
    void lazyDateUsesLanguageVersionOfInitialization() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_1_7);
            TopLevel scope = cx.initStandardObjects();
            cx.setLanguageVersion(Context.VERSION_ES6);
            Object result =
                    cx.evaluateString(
                            scope,
                            "Object.prototype.toString.call(Date.prototype)",
                            "test",
                            1,
                            null);
            assertEquals("[object Date]", result);
        }
    }

    @Test
    void symbolIsNotInitializedByInitStandardObjects() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel scope = cx.initStandardObjects();
            assertInstanceOf(LazilyLoadedCtor.class, rawGlobalValue(scope, "Symbol"));
        }
    }

    @Test
    void sealedScopeResolvesSymbol() {
        Utils.runWithAllModes(
                cx -> {
                    cx.setLanguageVersion(Context.VERSION_ES6);
                    TopLevel scope = cx.initStandardObjects(null, true);
                    Object result =
                            cx.evaluateString(
                                    scope,
                                    "[Symbol('a').toString(), typeof Symbol.iterator,"
                                            + " Symbol.keyFor(Symbol.for('k'))].join()",
                                    "test",
                                    1,
                                    null);
                    assertEquals("Symbol(a),symbol,k", result);
                    return null;
                });
    }

    @Test
    void symbolWrapperIgnoresReplacedGlobalSymbol() {
        Utils.assertWithAllModes_ES6(
                "[object Symbol],Symbol.iterator",
                "Symbol = null;\n"
                        + "var o = Object(Object.getOwnPropertySymbols(Array.prototype)[0]);\n"
                        + "[Object.prototype.toString.call(o), o.description].join()");
    }

    @Test
    void remainingBuiltinsAreNotInitializedByInitStandardObjects() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel scope = cx.initStandardObjects();
            for (String name :
                    new String[] {
                        "RegExp", "WeakRef", "FinalizationRegistry", "Math", "JSON", "Reflect"
                    }) {
                assertInstanceOf(LazilyLoadedCtor.class, rawGlobalValue(scope, name), name);
            }
        }
    }

    @Test
    void sealedScopeResolvesRemainingBuiltins() {
        Utils.runWithAllModes(
                cx -> {
                    cx.setLanguageVersion(Context.VERSION_ES6);
                    TopLevel scope = cx.initStandardObjects(null, true);
                    Object result =
                            cx.evaluateString(
                                    scope,
                                    "[/a/.test('a'), new WeakRef({}).deref() !== undefined,\n"
                                            + " typeof new FinalizationRegistry(function(){}).register,\n"
                                            + " Math.max(1, 2), JSON.stringify([1]), Reflect.has({a: 1}, 'a')].join()",
                                    "test",
                                    1,
                                    null);
                    assertEquals("true,true,function,2,[1],true", result);
                    return null;
                });
    }

    @Test
    void regExpAndCallSiteIgnoreReplacedGlobals() {
        Utils.assertWithAllModes_ES6(
                "a,b,2,function",
                "RegExp = null; CallSite = null;\n"
                        + "Error.prepareStackTrace = function(e, s) { return typeof s[0].getLineNumber };\n"
                        + "['a-b'.split(/-/).join(), [...'aXbX'.matchAll(/X/g)].length,"
                        + " new Error().stack].join()");
    }

    @Test
    void cachedWeakRefAndFinalizationRegistrySurviveReplacedGlobals() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel scope = cx.initStandardObjects();
            cx.evaluateString(
                    scope, "WeakRef = null; FinalizationRegistry = null;", "test", 1, null);

            Function weakRef = TopLevel.getBuiltinCtor(cx, scope, TopLevel.Builtins.WeakRef);
            assertEquals("WeakRef", ((BaseFunction) weakRef).getFunctionName());
            Function registry =
                    TopLevel.getBuiltinCtor(cx, scope, TopLevel.Builtins.FinalizationRegistry);
            assertEquals("FinalizationRegistry", ((BaseFunction) registry).getFunctionName());
        }
    }

    @Test
    void javaAccessGlobalsAreNotInitializedByInitStandardObjects() {
        try (Context cx = Context.enter()) {
            TopLevel scope = cx.initStandardObjects();
            for (String name :
                    new String[] {"Packages", "getClass", "JavaAdapter", "JavaImporter", "java"}) {
                assertInstanceOf(LazilyLoadedCtor.class, rawGlobalValue(scope, name), name);
            }
        }
    }

    @Test
    void sealedScopeResolvesJavaAccessGlobals() {
        Utils.runWithAllModes(
                cx -> {
                    TopLevel scope = cx.initStandardObjects(null, true);
                    Object result =
                            cx.evaluateString(
                                    scope,
                                    "var r = new JavaAdapter(java.lang.Runnable, {run: function() {}});\n"
                                            + "[r instanceof java.lang.Runnable, typeof getClass,\n"
                                            + " Packages.java.lang.String === java.lang.String,\n"
                                            + " typeof new JavaImporter(java.util)].join()",
                                    "test",
                                    1,
                                    null);
                    assertEquals("true,function,true,object", result);
                    return null;
                });
    }

    @Test
    void javaAdapterIgnoresReplacedGlobal() {
        Utils.assertWithAllModes(
                true,
                "JavaAdapter = null;\n"
                        + "new java.lang.Runnable({run: function() {}}) instanceof java.lang.Runnable");
    }

    @Test
    void safeScopeCannotCreateJavaAdapters() {
        try (Context cx = Context.enter()) {
            TopLevel scope = cx.initSafeStandardObjects();
            ScriptableObject.putProperty(
                    scope.getGlobalThis(), "Runnable", new NativeJavaClass(scope, Runnable.class));
            assertThrows(
                    EvaluatorException.class,
                    () ->
                            cx.evaluateString(
                                    scope, "new Runnable({run: function() {}})", "test", 1, null));
        }
    }

    @Test
    void javaAdapterDefinedAfterCachingIsStillUsed() {
        try (Context cx = Context.enter()) {
            TopLevel scope = cx.initSafeStandardObjects();
            JavaAdapter.init(cx, scope, false);
            ScriptableObject.putProperty(
                    scope.getGlobalThis(), "Runnable", new NativeJavaClass(scope, Runnable.class));
            Object result =
                    cx.evaluateString(
                            scope,
                            "new Runnable({run: function() {}}) instanceof Runnable",
                            "test",
                            1,
                            null);
            assertEquals(true, result);
        }
    }

    @Test
    void legacyConcatIgnoresReplacedGlobalArray() {
        Utils.assertWithAllModes_1_8(
                "x",
                "var o = Object.create(Array.prototype); o.length = 1; o[0] = 'x';\n"
                        + "Array = null; [].concat(o)[0]");
    }

    @Test
    void mapGroupByIgnoresReplacedGlobalMap() {
        Utils.assertWithAllModes_ES6(
                2,
                "var M = Map; Map = null; M.groupBy([1, 2, 3], function(x) { return x % 2 }).get(1).length");
    }

    @Test
    void captureStackTraceIgnoresReplacedGlobalError() {
        Utils.assertWithAllModes_ES6(
                "string",
                "var E = Error; Error = null; var o = {}; E.captureStackTrace(o); typeof o.stack");
    }

    @Test
    void promiseAnyIgnoresReplacedGlobalAggregateError() {
        Utils.runWithAllModes(
                cx -> {
                    cx.setLanguageVersion(Context.VERSION_ES6);
                    TopLevel scope = cx.initStandardObjects();
                    cx.evaluateString(
                            scope,
                            "var AE = AggregateError; AggregateError = null; var r;\n"
                                    + "Promise.any([Promise.reject(1)]).catch(function(e) {\n"
                                    + "  r = (e instanceof AE) + ':' + e.errors.join() });",
                            "test",
                            1,
                            null);
                    cx.processMicrotasks();
                    assertEquals("true:1", cx.evaluateString(scope, "r", "test", 1, null));
                    return null;
                });
    }

    @Test
    void eagerBuiltinsAreDefinedAsNonEnumerableGlobals() {
        Utils.assertWithAllModes_ES6(
                "function,function,object,false,false,false",
                "[typeof Function, typeof Object, typeof globalThis,"
                        + " Object.keys(globalThis).indexOf('Function') >= 0,"
                        + " Object.keys(globalThis).indexOf('Object') >= 0,"
                        + " Object.keys(globalThis).indexOf('globalThis') >= 0].join()");
    }

    @Test
    void functionMethodsHaveFunctionPrototype() {
        Utils.assertWithAllModes_ES6(
                true,
                "Object.getPrototypeOf(Function.prototype.call) === Function.prototype"
                        + " && Object.getPrototypeOf(Function.call) === Function.prototype");
    }

    @Test
    void typedArraysShareOneTypedArrayConstructor() {
        Utils.assertWithAllModes_ES6(
                "true,0",
                "[Object.getPrototypeOf(Int8Array) === Object.getPrototypeOf(Float64Array),"
                        + " Object.getOwnPropertySymbols(globalThis).length].join()");
    }

    @Test
    void typedArrayIsABuiltin() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel shared = cx.initStandardObjects();
            TopLevel child = new TopLevel();
            child.getGlobalThis().setPrototype(shared.getGlobalThis());
            child.cacheBuiltins(false);

            Object typedArray =
                    cx.evaluateString(shared, "Object.getPrototypeOf(Int8Array)", "test", 1, null);
            assertSame(
                    typedArray, TopLevel.getBuiltinCtor(cx, shared, TopLevel.Builtins.TypedArray));
            assertSame(
                    typedArray, TopLevel.getBuiltinCtor(cx, child, TopLevel.Builtins.TypedArray));
        }
    }

    @Test
    void collectionIteratorPrototypesAreNotGlobals() {
        Utils.assertWithAllModes_ES6(
                "undefined,undefined,true",
                "var mi = Object.getPrototypeOf(new Map().entries());\n"
                        + "[typeof globalThis['Map Iterator'], typeof globalThis['Set Iterator'],"
                        + " mi === Object.getPrototypeOf(new Map().keys())].join()");
    }

    @Test
    void intrinsicPrototypesAreNotGlobals() {
        Utils.assertWithAllModes_ES6(
                "0,true",
                "var names = ['ArrayIterator', 'StringIterator', 'RegExpStringIterator',"
                        + " 'JavaIterableIterator', 'JavaMapIterator', 'Symbol(GeneratorPrototype)',"
                        + " 'Symbol(IteratorPrototype)', 'Symbol(IteratorHelperPrototype)',"
                        + " 'Symbol(WrapForValidIteratorPrototype)'];\n"
                        + "[names.filter(function(n) { return n in globalThis; }).length,"
                        + " 'StopIteration' in globalThis].join()");
    }

    @Test
    void intrinsicPrototypesAreUsed() {
        Utils.assertWithAllModes_ES6(
                "true,true,true,true",
                "var IP = Object.getPrototypeOf(Object.getPrototypeOf([][Symbol.iterator]()));\n"
                        + "function* g() {}\n"
                        + "[typeof IP[Symbol.iterator] === 'function',"
                        + " Object.getPrototypeOf(''[Symbol.iterator]()) !== IP,"
                        + " Object.getPrototypeOf(Object.getPrototypeOf(new Map().keys())) === IP,"
                        + " Object.getPrototypeOf(g.prototype) ==="
                        + " Object.getPrototypeOf(Object.getPrototypeOf(g()))].join()");
    }

    @Test
    void stopIterationIsAGlobalIntrinsic() {
        Utils.assertWithAllModes_1_8(
                "true,true",
                "var SI = StopIteration; StopIteration = null;\n"
                        + "function g() { yield 1; }\n"
                        + "var it = g(); it.next(); var caught;\n"
                        + "try { it.next(); } catch (e) { caught = e; }\n"
                        + "[caught === SI, Object.keys(this).indexOf('StopIteration') < 0].join()");
    }

    @Test
    void isolateSharesIntrinsics() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel parent = cx.initStandardObjects();
            TopLevel isolate = TopLevel.createIsolate(parent);
            assertSame(
                    TopLevel.getIntrinsic(parent, TopLevel.Intrinsics.ArrayIteratorPrototype),
                    TopLevel.getIntrinsic(isolate, TopLevel.Intrinsics.ArrayIteratorPrototype));
        }
    }

    @Test
    void javaImporterIsDefinedOnImporterTopLevel() {
        try (Context cx = Context.enter()) {
            var scope = new ImporterTopLevel(cx);
            assertEquals(
                    "function,function",
                    cx.evaluateString(
                            scope,
                            "[typeof JavaImporter, typeof importPackage].join()",
                            "test",
                            1,
                            null));
        }
    }

    private static Object rawGlobalValue(TopLevel scope, String name) {
        return scope.getGlobalThis().getMap().query(name, 0).getRawValue();
    }
}
