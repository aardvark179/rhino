package org.mozilla.javascript.tests;

import org.junit.jupiter.api.Test;
import org.mozilla.javascript.testutils.Utils;

/**
 * Name increments and decrements, which compiled code splits into cached binding, read and write
 * operations.
 */
class NameIncrDecrCachingTest {

    @Test
    void globalInLoop() {
        Utils.assertWithAllModes_ES6(
                "5,5,4,6",
                "var n = 0; var m = 0; for (var i = 0; i < 5; i++) { n++; ++m; }\n"
                        + "[n, m--, m, ++n].join()");
    }

    @Test
    void globalFromFunction() {
        Utils.assertWithAllModes_ES6(
                "3,3", "var n = 0; function inc() { return ++n; } inc(); inc(); [inc(), n].join()");
    }

    @Test
    void postfixEvaluatesToConvertedOldValue() {
        Utils.assertWithAllModes_ES6(
                "number:5,6", "var n = '5'; var v = n++; typeof v + ':' + v + ',' + n");
    }

    @Test
    void bigIntStaysBigInt() {
        Utils.assertWithAllModes_ES6("bigint,2", "var n = 1n; n++; typeof n + ',' + n");
    }

    @Test
    void unboundNameThrowsReferenceError() {
        Utils.assertWithAllModes_ES6(
                "ReferenceError,false",
                "var r; try { undeclared++; r = 'no error'; } catch (e) { r = e.name; }\n"
                        + "[r, 'undeclared' in globalThis].join()");
    }

    @Test
    void closureVariable() {
        Utils.assertWithAllModes_ES6(
                "1,2,3",
                "function counter() { var c = 0; return function() { return ++c; }; }\n"
                        + "var f = counter(); [f(), f(), f()].join()");
    }

    @Test
    void withScopeObject() {
        Utils.assertWithAllModes_ES6(
                "1,0", "var x = 0; var o = {x: 0}; with (o) { x++; } [o.x, x].join()");
    }

    @Test
    void globalAccessor() {
        Utils.assertWithAllModes_ES6(
                "get,set:2,1",
                "var log = []; var v = 1;\n"
                        + "Object.defineProperty(globalThis, 'acc', {get() { log.push('get');"
                        + " return v; }, set(x) { log.push('set:' + x); v = x; }});\n"
                        + "var old = acc++; log.join() + ',' + old");
    }

    @Test
    void letInTdzThrows() {
        Utils.assertWithAllModes_ES6(
                "ReferenceError",
                "function f() { try { x++; return 'no error'; } catch (e) { return e.name; }"
                        + " let x = 1; } f()");
    }

    @Test
    void constThrowsTypeError() {
        Utils.assertWithAllModes_ES6(
                "TypeError,1",
                "const c = 1; var r; try { c++; r = 'no error'; } catch (e) { r = e.name; }"
                        + " [r, c].join()");
    }

    @Test
    void readOnlyGlobalInStrictMode() {
        Utils.assertWithAllModes_ES6(
                "NaN,TypeError",
                "var r = [NaN++];"
                        + " (function() { 'use strict'; try { NaN++; r.push('no error'); }"
                        + " catch (e) { r.push(e.name); } })(); r.join()");
    }
}
