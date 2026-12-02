package org.mozilla.javascript.tests;

import org.junit.jupiter.api.Test;
import org.mozilla.javascript.testutils.Utils;

/**
 * Block scopes with let and const bindings, which compiled code creates with a shape cached by the
 * block, and whose bindings it initializes through cached call sites.
 */
class BlockScopeCachingTest {

    @Test
    void blockInLoop() {
        Utils.assertWithAllModes_ES6(
                "0,2,6,12,20",
                "var out = [];\n"
                        + "for (var i = 0; i < 5; i++) { let a = i; const b = i * i; out.push(a + b); }\n"
                        + "out.join()");
    }

    @Test
    void closuresCaptureEachScope() {
        Utils.assertWithAllModes_ES6(
                "0,1,2",
                "var fs = [];\n"
                        + "for (var i = 0; i < 3; i++) { let x = i; fs.push(function() { return x; }); }\n"
                        + "fs.map(function(f) { return f(); }).join()");
    }

    @Test
    void scopesAreIndependent() {
        Utils.assertWithAllModes_ES6(
                "1,1,1",
                "var fs = []; for (var i = 0; i < 3; i++) { let x = 0;"
                        + " fs.push(function() { return ++x; }); }\n"
                        + "fs.map(function(f) { return f(); }).join()");
    }

    @Test
    void tdzInBlock() {
        Utils.assertWithAllModes_ES6(
                "ReferenceError,ReferenceError",
                "var out = []; for (var i = 0; i < 2; i++) {"
                        + " try { { x; let x = 1; } out.push('no error'); }"
                        + " catch (e) { out.push(e.name); } } out.join()");
    }

    @Test
    void tdzCapturedByClosure() {
        Utils.assertWithAllModes_ES6(
                "ReferenceError,1",
                "var out = []; { let f = function() { return y; };"
                        + " try { f(); } catch (e) { out.push(e.name); } let y = 1; out.push(f()); }"
                        + " out.join()");
    }

    @Test
    void constAssignmentThrows() {
        Utils.assertWithAllModes_ES6(
                "TypeError,1,TypeError,1",
                "var out = []; for (var i = 0; i < 2; i++) { const c = 1;"
                        + " try { c = 2; } catch (e) { out.push(e.name); } out.push(c); } out.join()");
    }

    @Test
    void letReassignedAndUninitializedLet() {
        Utils.assertWithAllModes_ES6(
                "undefined,2,undefined,2",
                "var out = []; for (var i = 0; i < 2; i++) { let a; out.push(String(a)); a = 2;"
                        + " out.push(a); } out.join()");
    }

    @Test
    void nestedBlocksShadow() {
        Utils.assertWithAllModes_ES6(
                "inner,outer,inner,outer",
                "var out = []; for (var i = 0; i < 2; i++) { let v = 'outer';"
                        + " { let v = 'inner'; out.push(v); } out.push(v); } out.join()");
    }

    @Test
    void blockWithFunctionDeclaration() {
        Utils.assertWithAllModes_ES6(
                "1,2",
                "var out = []; for (var i = 1; i < 3; i++) { let n = i;"
                        + " function f() { return n; } out.push(f()); } out.join()");
    }

    @Test
    void manyBindings() {
        Utils.assertWithAllModes_ES6(
                "15,15",
                "var out = []; for (var i = 0; i < 2; i++) { let a = 1, b = 2, c = 3;"
                        + " const d = 4, e = 5; out.push(a + b + c + d + e); } out.join()");
    }
}
