/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript.xmlimpl.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mozilla.javascript.Context.FEATURE_E4X;

import org.junit.jupiter.api.Test;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.EvaluatorException;
import org.mozilla.javascript.testutils.Utils;

/** A basic test for E4X. */
public class E4XBasicTest {
    @Test
    public void smokeTest() {
        String source =
                "var v = <doc name=\"theName\"><body><text>theText</text></body></doc>;\n"
                        + "v.@name + ':' + v.*.text";
        Utils.assertWithAllModes("theName:theText", source);
    }

    @Test
    public void sealedScopeResolvesE4X() {
        Utils.runWithAllModes(
                cx -> {
                    var scope = cx.initStandardObjects(null, true);
                    Object result =
                            cx.evaluateString(
                                    scope,
                                    "var x = <a><b>1</b></a>;\n"
                                            + "[x.b.toString(), typeof XMLList, new QName('n').localName,"
                                            + " new Namespace('p', 'u').prefix].join()",
                                    "test",
                                    1,
                                    null);
                    assertEquals("1,function,n,p", result);
                    return null;
                });
    }

    @Test
    public void xmlInstanceofIgnoresReplacedGlobals() {
        Utils.assertWithAllModes(
                "true,true",
                "var X = XML, L = XMLList, a = <a/>, l = new L('<a/><b/>');\n"
                        + "XML = null; XMLList = null;\n"
                        + "[a instanceof X, l instanceof X].join()");
    }

    @Test
    public void parseErrorIfFeatureIsDisabledOnAttribute() {
        String source = "v.@name";

        var contextFactoryNoE4X = Utils.contextFactoryWithFeatureDisabled(FEATURE_E4X);
        Utils.assertException(
                contextFactoryNoE4X,
                Context.VERSION_ECMASCRIPT,
                EvaluatorException.class,
                "missing name after . operator (test#1)",
                source);
    }

    @Test
    public void parseErrorIfFeatureIsDisabledOnStar() {
        String source = "v.*.text";

        var contextFactoryNoE4X = Utils.contextFactoryWithFeatureDisabled(FEATURE_E4X);
        Utils.assertException(
                contextFactoryNoE4X,
                Context.VERSION_ECMASCRIPT,
                EvaluatorException.class,
                "missing name after . operator (test#1)",
                source);
    }
}
