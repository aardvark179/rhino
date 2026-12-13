package org.mozilla.javascript;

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
}
