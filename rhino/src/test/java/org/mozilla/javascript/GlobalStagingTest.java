package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GlobalStagingTest {

    private static Object ownKeys(Context cx, TopLevel scope) {
        return cx.evaluateString(
                scope,
                "Reflect.ownKeys(globalThis).map(function(k) {\n"
                        + "  var d = Object.getOwnPropertyDescriptor(globalThis, k);\n"
                        + "  return String(k) + ':' + d.enumerable + d.writable + d.configurable;\n"
                        + "}).join()",
                "t",
                1,
                null);
    }

    private static Object descriptors(TopLevel scope) {
        return ((CompactSlotMap<?, ?>) scope.getGlobalThis().getMap()).getDescriptors();
    }

    @Test
    void globalsFromTheSameTemplateShareTheirMap() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            var a = cx.initStandardObjects();
            var b = cx.initStandardObjects();
            var c = cx.initStandardObjects();
            assertSame(descriptors(b), descriptors(c));
            assertEquals(ownKeys(cx, a), ownKeys(cx, c));
            assertFalse(a.getGlobalThis().getMap() instanceof GlobalStaging);
        }
    }

    @Test
    void reinitializingAScopeKeepsItsGlobals() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            var fresh = cx.initStandardObjects();
            var scope = cx.initStandardObjects();
            cx.evaluateString(scope, "var mine = 1;", "t", 1, null);
            cx.initStandardObjects(scope);
            assertEquals(ownKeys(cx, fresh) + ",mine:truetruefalse", ownKeys(cx, scope));
            assertEquals(1, cx.evaluateString(scope, "mine", "t", 1, null));
        }
    }

    @Test
    void customGlobalGetsTheSameGlobals() {
        try (Context cx = Context.enter()) {
            cx.setLanguageVersion(Context.VERSION_ES6);
            var fresh = cx.initStandardObjects();
            var scope = new TopLevel(new NativeObject());
            cx.initStandardObjects(scope);
            assertEquals(ownKeys(cx, fresh), ownKeys(cx, scope));
        }
    }

    @Test
    void readingAStagedDefinitionInstallsWhatWasStaged() {
        try (Context cx = Context.enter()) {
            var template = new ContextBuilder().languageVersion(Context.VERSION_ES6).build();
            var scope = new TopLevel();
            scope.startStaging(template);
            try {
                scope.defineProperty("first", 1, ScriptableObject.DONTENUM);
                scope.putGlobal("second", 2);
                assertTrue(scope.getGlobalThis().getMap() instanceof GlobalStaging);
                assertEquals(2, scope.getGlobalThis().get("second", scope.getGlobalThis()));
                assertFalse(scope.getGlobalThis().getMap() instanceof GlobalStaging);
                scope.defineProperty("third", 3, 0);
            } finally {
                scope.endStaging();
            }
            var global = scope.getGlobalThis();
            assertEquals(1, global.get("first", global));
            assertEquals(ScriptableObject.DONTENUM, global.getAttributes("first"));
            assertEquals(0, global.getAttributes("second"));
            assertEquals(3, global.get("third", global));
            assertEquals(2, global.getIds().length);
        }
    }
}
