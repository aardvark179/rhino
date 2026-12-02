package org.mozilla.javascript.tests;

import org.junit.jupiter.api.Test;
import org.mozilla.javascript.testutils.Utils;

/**
 * for-of iteration, which reads an iterator's next method once and caches the reads of each
 * result's done and value properties.
 */
class ForOfCachingTest {

    @Test
    void builtinIterables() {
        Utils.assertWithAllModes_ES6(
                "1,2,3|a:1,b:2|x,y|8",
                "var out = []; for (var v of [1, 2, 3]) out.push(v); var r = [out.join()];\n"
                        + "out = []; for (var [k, v] of new Map([['a', 1], ['b', 2]]))"
                        + " out.push(k + ':' + v); r.push(out.join());\n"
                        + "out = []; for (var c of 'xy') out.push(c); r.push(out.join());\n"
                        + "function* g() { yield 3; yield 5; } var s = 0; for (var n of g()) s += n;"
                        + " r.push(s); r.join('|')");
    }

    @Test
    void nextIsReadOnce() {
        Utils.assertWithAllModes_ES6(
                "1,0,1,2",
                "var reads = 0; var i = 0;\n"
                        + "var it = {get next() { reads++; return function() {"
                        + " return i < 3 ? {value: i++, done: false} : {done: true}; }; }};\n"
                        + "var iterable = {[Symbol.iterator]() { return it; }};\n"
                        + "var out = []; for (var v of iterable) out.push(v); reads + ',' + out.join()");
    }

    @Test
    void doneAndValueAccessorsAreCalledEachStep() {
        Utils.assertWithAllModes_ES6(
                "done,value,done,value,done",
                "var log = []; var n = 0;\n"
                        + "var proto = {get done() { log.push('done'); return n > 2; },"
                        + " get value() { log.push('value'); return n; }};\n"
                        + "var iterable = {[Symbol.iterator]() { return {next() { n++;"
                        + " return Object.create(proto); }}; }};\n"
                        + "for (var v of iterable) {} log.join()");
    }

    @Test
    void resultShapesVary() {
        Utils.assertWithAllModes_ES6(
                "0,1,2,3,4,5",
                "var i = 0; var iterable = {[Symbol.iterator]() { return {next() {"
                        + " var r = i % 2 ? {done: false, value: i} : {value: i, done: false};"
                        + " if (i % 3 == 0) r.extra = 1; if (i > 5) return {done: true}; i++;"
                        + " return r; }}; }};\n"
                        + "var out = []; for (var v of iterable) out.push(v); out.join()");
    }

    @Test
    void missingDoneAndValue() {
        Utils.assertWithAllModes_ES6(
                "true,true",
                "var n = 0; var iterable = {[Symbol.iterator]() { return {next() {"
                        + " return n++ < 2 ? {} : {done: 1}; }}; }};\n"
                        + "var out = []; for (var v of iterable) out.push(v === undefined); out.join()");
    }

    @Test
    void nonCallableNextThrows() {
        Utils.assertWithAllModes_ES6(
                "TypeError",
                "var iterable = {[Symbol.iterator]() { return {next: 1}; }};"
                        + " try { for (var v of iterable) {} 'no error' } catch (e) { e.name }");
    }

    @Test
    void nestedLoops() {
        Utils.assertWithAllModes_ES6(
                "11,12,21,22",
                "var out = []; for (var a of [1, 2]) for (var b of [1, 2]) out.push('' + a + b);"
                        + " out.join()");
    }
}
