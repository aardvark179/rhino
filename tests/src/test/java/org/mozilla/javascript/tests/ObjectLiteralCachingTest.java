package org.mozilla.javascript.tests;

import org.junit.jupiter.api.Test;
import org.mozilla.javascript.testutils.Utils;

/**
 * Object literals with plain value properties, which compiled code creates with a shape cached by
 * the literal.
 */
class ObjectLiteralCachingTest {

    @Test
    void literalInLoop() {
        Utils.assertWithAllModes_ES6(
                "0:0,1:2,2:4",
                "var out = []; for (var i = 0; i < 3; i++) { var o = {a: i, b: i * 2};"
                        + " out.push(o.a + ':' + o.b); } out.join()");
    }

    @Test
    void propertyOrderIsKept() {
        Utils.assertWithAllModes_ES6(
                "z,a,m|z,a,m",
                "function f() { return Object.keys({z: 1, a: 2, m: 3}).join(); }"
                        + " f() + '|' + f()");
    }

    @Test
    void objectsAreIndependent() {
        Utils.assertWithAllModes_ES6(
                "1,2,true,true",
                "function f() { return {a: 1}; } var x = f(); var y = f(); y.a = 2; x.b = true;"
                        + " [x.a, y.a, x.b, y.b === undefined].join()");
    }

    @Test
    void attributesAreDefault() {
        Utils.assertWithAllModes_ES6(
                "true,true,true,true,true,true",
                "function f() { return {a: 1}; } var out = [];"
                        + " for (var i = 0; i < 2; i++) { var d = Object.getOwnPropertyDescriptor(f(), 'a');"
                        + " out.push(d.writable, d.enumerable, d.configurable); } out.join()");
    }

    @Test
    void valuesEvaluatedInOrder() {
        Utils.assertWithAllModes_ES6(
                "a,b,a,b",
                "var log = []; function v(x) { log.push(x); return x; }"
                        + " for (var i = 0; i < 2; i++) { ({a: v('a'), b: v('b')}); } log.join()");
    }

    @Test
    void methodsAndSuper() {
        Utils.assertWithAllModes_ES6(
                "1:p,2:p",
                "var proto = {p() { return 'p'; }}; var out = [];"
                        + " for (var i = 1; i < 3; i++) { var o = {n: i, m() { return this.n + ':'"
                        + " + super.p(); }}; Object.setPrototypeOf(o, proto); out.push(o.m()); }"
                        + " out.join()");
    }

    @Test
    void protoKeySetsPrototype() {
        Utils.assertWithAllModes_ES6(
                "true,false",
                "var p = {}; function f() { return {__proto__: p, a: 1}; } var o = f();"
                        + " [Object.getPrototypeOf(o) === p, o.hasOwnProperty('__proto__')].join()");
    }

    @Test
    void duplicateKeysKeepLastValue() {
        Utils.assertWithAllModes_ES6(
                "2,1|2,1",
                "function f() { var o = {a: 1, a: 2}; return o.a + ',' + Object.keys(o).length; }"
                        + " f() + '|' + f()");
    }

    @Test
    void otherKeyKinds() {
        Utils.assertWithAllModes_ES6(
                "1,2,3,4,5",
                "function f() { var k = 'c'; return {'a-b': 1, 0: 2, [k]: 3, get d() { return 4; },"
                        + " ...{e: 5}}; } var o = f(); f(); [o['a-b'], o[0], o.c, o.d, o.e].join()");
    }

    @Test
    void addingAfterCreation() {
        Utils.assertWithAllModes_ES6(
                "1,2,3,4,5,6",
                "function f() { return {a: 1, b: 2}; } var o = f(); o.c = 3; o.d = 4; o.e = 5;"
                        + " o.f = 6; [o.a, o.b, o.c, o.d, o.e, o.f].join()");
    }
}
