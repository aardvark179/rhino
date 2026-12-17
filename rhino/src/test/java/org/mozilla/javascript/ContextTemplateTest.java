package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.junit.jupiter.api.Test;

class ContextTemplateTest {

    @Test
    void equalConfigsShareTemplate() {
        var a =
                new ContextBuilder()
                        .languageVersion(Context.VERSION_ES6)
                        .feature(Context.FEATURE_THREAD_SAFE_OBJECTS, true)
                        .build();
        var b =
                new ContextBuilder()
                        .feature(Context.FEATURE_THREAD_SAFE_OBJECTS, true)
                        .languageVersion(Context.VERSION_ES6)
                        .build();
        assertSame(a, b);
    }

    @Test
    void differentConfigsGiveDifferentTemplates() {
        var base = new ContextBuilder().languageVersion(Context.VERSION_ES6);
        assertNotSame(base.build(), new ContextBuilder().languageVersion(180).build());
        assertNotSame(base.build(), new ContextBuilder().languageVersion(200).safe(true).build());
        assertNotSame(
                base.build(),
                new ContextBuilder()
                        .languageVersion(200)
                        .feature(Context.FEATURE_E4X, true)
                        .build());
    }

    @Test
    void contextsWithSameSnapshotShareTemplate() {
        try (Context cx1 = Context.enter()) {
            cx1.setLanguageVersion(Context.VERSION_ES6);
            var t1 = ContextBuilder.from(cx1, false).build();
            try (Context cx2 = new ContextFactory().enterContext()) {
                cx2.setLanguageVersion(Context.VERSION_ES6);
                assertSame(t1, ContextBuilder.from(cx2, false).build());
                assertNotSame(t1, ContextBuilder.from(cx2, true).build());
            }
        }
    }

    @Test
    void snapshotReflectsOverriddenHasFeature() {
        var factory =
                new ContextFactory() {
                    @Override
                    protected boolean hasFeature(Context cx, int featureIndex) {
                        if (featureIndex == Context.FEATURE_THREAD_SAFE_OBJECTS) {
                            return true;
                        }
                        return super.hasFeature(cx, featureIndex);
                    }
                };
        try (Context cx = factory.enterContext()) {
            var config = ContextBuilder.from(cx, false).config();
            assertTrue(config.hasFeature(Context.FEATURE_THREAD_SAFE_OBJECTS));
            assertEquals(cx.getLanguageVersion(), config.getLanguageVersion());
        }
        try (Context cx = Context.enter()) {
            var config = ContextBuilder.from(cx, false).config();
            assertEquals(
                    cx.hasFeature(Context.FEATURE_THREAD_SAFE_OBJECTS),
                    config.hasFeature(Context.FEATURE_THREAD_SAFE_OBJECTS));
        }
    }

    @Test
    void untrackedFeatureIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ContextBuilder().feature(Context.FEATURE_STRICT_MODE, true));
    }

    @Test
    void templateInitializesStandardObjects() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel scope =
                    ContextBuilder.from(cx, false).build().initStandardObjects(cx, null, false);
            assertNotNull(scope.get("Map", scope));
            assertNotNull(scope.get("Packages", scope));
            TopLevel safe =
                    ContextBuilder.from(cx, true).build().initStandardObjects(cx, null, true);
            assertNotNull(safe.get("Map", safe));
            assertSame(Scriptable.NOT_FOUND, safe.get("Packages", safe));
            assertEquals(
                    3,
                    ((Number) cx.evaluateString(scope, "[1,2,3].length", "t", 1, null)).intValue());
        }
    }

    @Test
    void es5ScopeLacksEs6Builtins() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_1_8);
            TopLevel scope = cx.initSafeStandardObjects();
            assertSame(Scriptable.NOT_FOUND, scope.get("Map", scope));
        }
    }

    @Test
    void lazyBuiltinsUseTheTemplateTheScopeWasBuiltFrom() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            TopLevel scope = cx.initSafeStandardObjects();
            cx.setLanguageVersion(Context.VERSION_1_8);
            Object proto = cx.evaluateString(scope, "RegExp.prototype", "t", 1, null);
            assertFalse(proto instanceof Callable);
        }
    }

    @Test
    void lazyBuiltinsFollowTheTemplateForOlderLanguageVersions() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_1_8);
            TopLevel scope = cx.initSafeStandardObjects();
            cx.setLanguageVersion(Context.VERSION_ES6);
            Object proto = cx.evaluateString(scope, "RegExp.prototype", "t", 1, null);
            assertTrue(proto instanceof Callable);
        }
    }

    @Test
    void initContextExposesTheTemplateConfig() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            var template = ContextBuilder.from(cx, true).build();
            var ic = new InitContext(cx, template, true);
            assertSame(cx, ic.getContext());
            assertSame(template.getConfig(), ic.getConfig());
            assertEquals(Context.VERSION_ES6, ic.getLanguageVersion());
            assertTrue(ic.isSealed());
        }
    }

    @Test
    void strictModeContextGivesBuiltinsTheirFunctionLayout() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            cx.setIsStrictMode(true);
            var scope = cx.initStandardObjects();
            Object keys =
                    cx.evaluateString(
                            scope,
                            "Object.getOwnPropertyNames(Array.prototype.push) + ' / '"
                                    + " + Object.getOwnPropertyNames(Object.keys)",
                            "t",
                            1,
                            null);
            assertEquals("length,name,arity / length,name,arity", keys);
        }
    }

    @Test
    void templateSurvivesSerialization() throws Exception {
        var factory =
                new ContextFactory() {
                    @Override
                    protected boolean hasFeature(Context cx, int featureIndex) {
                        return featureIndex == Context.FEATURE_JAVA_SERIALIZATION
                                || super.hasFeature(cx, featureIndex);
                    }
                };
        try (Context cx = factory.enterContext()) {
            var template = new ContextBuilder().languageVersion(Context.VERSION_ES6).build();
            var bytes = new ByteArrayOutputStream();
            try (var out = new ObjectOutputStream(bytes)) {
                out.writeObject(template);
            }
            try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                assertSame(template, in.readObject());
            }
        }
    }
}
