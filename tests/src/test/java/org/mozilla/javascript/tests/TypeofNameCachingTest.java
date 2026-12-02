package org.mozilla.javascript.tests;

import org.junit.jupiter.api.Test;
import org.mozilla.javascript.testutils.Utils;

/** typeof applied to names, which compiled code caches for bound and unbound names. */
class TypeofNameCachingTest {

    @Test
    void boundGlobals() {
        Utils.assertWithAllModes_ES6(
                "number,string,function,object",
                "var n = 1; var s = 'a'; function f() {}\n"
                        + "function g() { return [typeof n, typeof s, typeof f, typeof Math]; }\n"
                        + "g(); g().join()");
    }

    @Test
    void unboundNameIsUndefined() {
        Utils.assertWithAllModes_ES6(
                "undefined,undefined",
                "function g() { return typeof notDefinedAnywhere; } [g(), g()].join()");
    }

    @Test
    void nameDefinedAfterFirstCheck() {
        Utils.assertWithAllModes_ES6(
                "undefined,number,undefined",
                "function g() { return typeof later; } var out = [g()];"
                        + " globalThis.later = 1; out.push(g()); delete globalThis.later;"
                        + " out.push(g()); out.join()");
    }

    @Test
    void valueTypeChanges() {
        Utils.assertWithAllModes_ES6(
                "number,string,undefined,object",
                "var v = 1; function g() { return typeof v; } var out = [g()];"
                        + " v = 's'; out.push(g()); v = undefined; out.push(g()); v = null;"
                        + " out.push(g()); out.join()");
    }

    @Test
    void lazyBuiltin() {
        Utils.assertWithAllModes_ES6(
                "function,function", "function g() { return typeof Map; } [g(), g()].join()");
    }

    @Test
    void closureVariable() {
        Utils.assertWithAllModes_ES6(
                "number,string",
                "function outer() { var x = 1;"
                        + " function g() { return typeof x; } var a = g(); x = 's';"
                        + " return [a, g()]; } outer().join()");
    }

    @Test
    void letInTdzThrows() {
        Utils.assertWithAllModes_ES6(
                "ReferenceError",
                "function f() { try { typeof x; return 'no error'; } catch (e) { return e.name; }"
                        + " let x = 1; } f()");
    }

    @Test
    void globalAccessor() {
        Utils.assertWithAllModes_ES6(
                "boolean,1",
                "var n = 0;"
                        + " Object.defineProperty(globalThis, 'acc', {get() { n++; return true; }});"
                        + " [typeof acc, n].join()");
    }
}
