package org.mozilla.javascript.tests;

import org.junit.jupiter.api.Test;
import org.mozilla.javascript.testutils.Utils;

/** Property increments and decrements, which compiled code splits into cached reads and writes. */
class PropertyIncrDecrCachingTest {

    @Test
    void prefixAndPostfixInLoop() {
        Utils.assertWithAllModes_ES6(
                "5,5,6,4",
                "var o = {a: 0, b: 0}; var r = [];\n"
                        + "for (var i = 0; i < 5; i++) { o.a++; ++o.b; }\n"
                        + "r.push(o.a); r.push(o.b--); r.push(++o.a); r.push(o.b); r.join()");
    }

    @Test
    void postfixEvaluatesToConvertedOldValue() {
        Utils.assertWithAllModes_ES6(
                "number:5,6", "var o = {a: '5'}; var v = o.a++; typeof v + ':' + v + ',' + o.a");
    }

    @Test
    void bigIntStaysBigInt() {
        Utils.assertWithAllModes_ES6("bigint,2", "var o = {a: 1n}; o.a++; typeof o.a + ',' + o.a");
    }

    @Test
    void missingPropertyBecomesNaN() {
        Utils.assertWithAllModes_ES6(
                "NaN,NaN,true", "var o = {}; var v = o.a++; [v, o.a, 'a' in o].join()");
    }

    @Test
    void prototypePropertyIsShadowed() {
        Utils.assertWithAllModes_ES6(
                "1,2,true",
                "var proto = {a: 1}; var o = Object.create(proto); o.a++;\n"
                        + "[proto.a, o.a, o.hasOwnProperty('a')].join()");
    }

    @Test
    void accessorsAreCalledOnceEach() {
        Utils.assertWithAllModes_ES6(
                "get,set:2,1",
                "var log = []; var v = 1;\n"
                        + "var o = {get a() { log.push('get'); return v; },"
                        + " set a(x) { log.push('set:' + x); v = x; }};\n"
                        + "var old = o.a++; log.join() + ',' + old");
    }

    @Test
    void receiverIsEvaluatedOnce() {
        Utils.assertWithAllModes_ES6(
                "1,1",
                "var n = 0; var o = {a: 0}; function f() { n++; return o; }\n"
                        + "f().a++; [n, o.a].join()");
    }

    @Test
    void sameShapeObjects() {
        Utils.assertWithAllModes_ES6(
                "1,2,3",
                "function f(o) { o.x++; return o.x; }\n"
                        + "[{x: 0, y: 0}, {x: 1, y: 0}, {x: 2, y: 0}].map(f).join()");
    }

    @Test
    void undefinedReceiverThrows() {
        Utils.assertWithAllModes_ES6(
                "TypeError", "var o; try { o.a++; 'no error' } catch (e) { e.name }");
    }

    @Test
    void readOnlyPropertyIsUnchanged() {
        Utils.assertWithAllModes_ES6(
                "1", "var o = {}; Object.defineProperty(o, 'a', {value: 1}); o.a++; String(o.a)");
    }

    @Test
    void primitiveReceiverThrowsInStrictMode() {
        Utils.assertWithAllModes_ES6(
                "TypeError,NaN",
                "var r = [];"
                        + " (function() { 'use strict'; try { 'abc'.foo++; r.push('no error'); }"
                        + " catch (e) { r.push(e.name); } })();"
                        + " r.push('abc'.foo++); r.join()");
    }
}
