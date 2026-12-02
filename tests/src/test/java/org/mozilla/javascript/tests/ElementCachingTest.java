package org.mozilla.javascript.tests;

import org.junit.jupiter.api.Test;
import org.mozilla.javascript.testutils.Utils;

/**
 * Element reads and writes, which compiled code caches for string and symbol keys, and links to
 * dense storage for arrays.
 */
class ElementCachingTest {

    @Test
    void stringKeyInLoop() {
        Utils.assertWithAllModes_ES6(
                "10,5",
                "var o = {a: 2}; var k = 'a'; var s = 0;\n"
                        + "for (var i = 0; i < 5; i++) { s += o[k]; o[k] = o[k] + 0; }\n"
                        + "o[k] = 5; [s, o.a].join()");
    }

    @Test
    void keyChangesAtSameSite() {
        Utils.assertWithAllModes_ES6(
                "1,2,3,4,5,6",
                "var o = {a: 1, b: 2, c: 3, d: 4, e: 5, f: 6}; var out = [];\n"
                        + "function g(k) { return o[k]; }\n"
                        + "['a', 'b', 'c', 'd', 'e', 'f'].forEach(function(k) { out.push(g(k)); });"
                        + " out.join()");
    }

    @Test
    void indexLikeStringKeyIsNotTreatedAsName() {
        Utils.assertWithAllModes_ES6(
                "x,y,x,y",
                "var o = {0: 'x', 1: 'y'}; function g(k) { return o[k]; }\n"
                        + "[g('0'), g('1'), g(0), g(1)].join()");
    }

    @Test
    void symbolKey() {
        Utils.assertWithAllModes_ES6(
                "1,1,2,true",
                "var s = Symbol('s'); var t = Symbol('t'); var o = {}; o[s] = 1;\n"
                        + "function g(k) { return o[k]; } var out = [g(s), g(s)];"
                        + " o[s] = 2; out.push(g(s)); out.push(g(t) === undefined); out.join()");
    }

    @Test
    void wellKnownSymbolOnPrototype() {
        Utils.assertWithAllModes_ES6(
                "function,function",
                "function g(o) { return typeof o[Symbol.iterator]; } [g([]), g('')].join()");
    }

    @Test
    void elementAdditionAndPrototypeShadowing() {
        Utils.assertWithAllModes_ES6(
                "1,2,1,true",
                "var proto = {a: 1}; function make() { return Object.create(proto); }\n"
                        + "function set(o, k, v) { o[k] = v; }\n"
                        + "var x = make(); var y = make(); var before = x.a; set(x, 'a', 2);"
                        + " [before, x.a, y.a, x.hasOwnProperty('a')].join()");
    }

    @Test
    void readOnlyPrototypePropertyIsNotShadowed() {
        Utils.assertWithAllModes_ES6(
                "1,false",
                "var proto = {}; Object.defineProperty(proto, 'a', {value: 1});\n"
                        + "var o = Object.create(proto); var k = 'a'; o[k] = 2;"
                        + " [o.a, o.hasOwnProperty('a')].join()");
    }

    @Test
    void elementMethodCall() {
        Utils.assertWithAllModes_ES6(
                "1,2,a",
                "function C(v) { this.v = v; } C.prototype.get = function() { return this.v; };\n"
                        + "var s = Symbol(); C.prototype[s] = function() { return 'a'; };\n"
                        + "var m = 'get'; var c = new C(1);"
                        + " [c[m](), new C(2)[m](), c[s]()].join()");
    }

    @Test
    void optionalElementMethodCall() {
        Utils.assertWithAllModes_ES6(
                "1,,",
                "var m = 'm'; function f(o) { return o[m]?.(); }\n"
                        + "[f({m() { return 1; }}), f({m: undefined}), f({})].join()");
    }

    @Test
    void elementAccessor() {
        Utils.assertWithAllModes_ES6(
                "1,2,3",
                "var n = 0; var o = {get a() { return ++n; }}; var k = 'a'; var out = [];\n"
                        + "for (var i = 0; i < 3; i++) { out.push(o[k]); } out.join()");
    }

    @Test
    void denseArrayReadsAndWrites() {
        Utils.assertWithAllModes_ES6(
                "15,2,4,6,8,10",
                "var a = [1, 2, 3, 4, 5]; var s = 0;\n"
                        + "for (var i = 0; i < a.length; i++) { s += a[i]; a[i] = a[i] * 2; }\n"
                        + "s + ',' + a.join()");
    }

    @Test
    void arrayHolesReadThroughPrototype() {
        Utils.assertWithAllModes_ES6(
                "0,p,2",
                "Array.prototype[1] = 'p'; var a = [0, , 2]; var out = [];"
                        + " for (var i = 0; i < 3; i++) { out.push(a[i]); }"
                        + " delete Array.prototype[1]; out.join()");
    }

    @Test
    void arrayWritesBeyondLengthGrow() {
        Utils.assertWithAllModes_ES6(
                "3,0,1,2",
                "var a = []; for (var i = 0; i < 3; i++) { a[i] = i; } a.length + ',' + a.join()");
    }

    @Test
    void frozenArrayIsNotWritten() {
        Utils.assertWithAllModes_ES6(
                "1,2",
                "var a = [1, 2]; function set(i) { a[i] = 9; } set(0); a = Object.freeze([1, 2]);"
                        + " set(0); set(1); a.join()");
    }

    @Test
    void readOnlyArrayElementIsNotWritten() {
        Utils.assertWithAllModes_ES6(
                "1,9",
                "var a = [1, 2]; Object.defineProperty(a, 0, {value: 1, writable: false});\n"
                        + "for (var i = 0; i < 2; i++) { a[i] = 9; } a.join()");
    }

    @Test
    void arrayStringKeysAndFractionalIndexes() {
        Utils.assertWithAllModes_ES6(
                "3,x,true",
                "var a = [1, 2, 3]; a[1.5] = 'x'; var k = 'length';"
                        + " [a[k], a[1.5], a[-1] === undefined].join()");
    }
}
