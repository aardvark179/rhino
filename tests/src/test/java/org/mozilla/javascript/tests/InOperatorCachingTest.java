package org.mozilla.javascript.tests;

import org.junit.jupiter.api.Test;
import org.mozilla.javascript.testutils.Utils;

/**
 * The in operator with a literal property name, which compiled code caches by the shapes of an
 * object and its prototypes.
 */
class InOperatorCachingTest {

    @Test
    void ownAndInheritedAndMissing() {
        Utils.assertWithAllModes_ES6(
                "true,true,false,true",
                "var proto = {b: 1}; var o = Object.create(proto); o.a = 1;\n"
                        + "function f(o) { return ['a' in o, 'b' in o, 'c' in o,"
                        + " 'toString' in o]; } f(o); f(o).join()");
    }

    @Test
    void propertyAddedAndDeleted() {
        Utils.assertWithAllModes_ES6(
                "false,true,false",
                "var o = {}; function f() { return 'x' in o; } var out = [f()];"
                        + " o.x = undefined; out.push(f()); delete o.x; out.push(f()); out.join()");
    }

    @Test
    void propertyAddedToPrototype() {
        Utils.assertWithAllModes_ES6(
                "false,true,false",
                "var proto = {}; var o = Object.create(proto); function f() { return 'x' in o; }"
                        + " var out = [f()]; proto.x = 1; out.push(f());"
                        + " Object.setPrototypeOf(o, null); out.push(f()); out.join()");
    }

    @Test
    void prototypeReplaced() {
        Utils.assertWithAllModes_ES6(
                "true,false",
                "var o = Object.create({x: 1}); function f() { return 'x' in o; } var out = [f()];"
                        + " Object.setPrototypeOf(o, {}); out.push(f()); out.join()");
    }

    @Test
    void accessorIsNotCalled() {
        Utils.assertWithAllModes_ES6(
                "true,0", "var n = 0; var o = {get a() { n++; }}; ['a' in o, n].join()");
    }

    @Test
    void primitiveRightOperandThrows() {
        Utils.assertWithAllModes_ES6(
                "TypeError", "try { 'length' in 'abc'; 'no error' } catch (e) { e.name }");
    }

    @Test
    void arraysAndIndexes() {
        Utils.assertWithAllModes_ES6(
                "true,true,false,true",
                "var a = [1]; ['length' in a, '0' in a, '1' in a, 'push' in a].join()");
    }

    @Test
    void namesWithOtherCharacters() {
        Utils.assertWithAllModes_ES6(
                "true,true,true",
                "var o = {'a:b': 1, 'a.b': 1, '': 1}; ['a:b' in o, 'a.b' in o, '' in o].join()");
    }

    @Test
    void proxyHasTrap() {
        Utils.assertWithAllModes_ES6(
                "true,x",
                "var log = []; var p = new Proxy({}, {has(t, k) { log.push(k); return true; }});"
                        + " ['x' in p, log.join()].join()");
    }

    @Test
    void conditionAndValueContexts() {
        Utils.assertWithAllModes_ES6(
                "yes,true",
                "var o = {a: 1}; var r = []; if ('a' in o) r.push('yes'); if ('b' in o) r.push('no');"
                        + " var v = 'a' in o; r.push(v); r.join()");
    }
}
