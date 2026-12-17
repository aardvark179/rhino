package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mozilla.javascript.ClassDescriptor.Destination.CTOR;
import static org.mozilla.javascript.ClassDescriptor.Destination.PROTO;

import org.junit.jupiter.api.Test;

class ClassSpecTest {

    private static final ClassSpec<NativeObject> SPEC =
            new ClassDescriptor.Builder<NativeObject>("Test", 0, (cx, f, nt, s, t, a) -> null)
                    .withMethod(CTOR, "always", 0, (cx, f, nt, s, t, a) -> null)
                    .fromVersion(Context.VERSION_ES6)
                    .withMethod(CTOR, "modern", 0, (cx, f, nt, s, t, a) -> null)
                    .withMethod(PROTO, "modernProto", 0, (cx, f, nt, s, t, a) -> null)
                    .fromVersion(0)
                    .withMethod(PROTO, "alsoAlways", 0, (cx, f, nt, s, t, a) -> null)
                    .buildSpec();

    private static ContextTemplate template(int version) {
        return new ContextBuilder().languageVersion(version).build();
    }

    @Test
    void membersAreFilteredByLanguageVersion() {
        var legacy = template(Context.VERSION_1_8).resolve(SPEC);
        assertNotNull(legacy.findCtorDesc("always"));
        assertNotNull(legacy.findProtoDesc("alsoAlways"));
        assertNull(legacy.findCtorDesc("modern"));
        assertNull(legacy.findProtoDesc("modernProto"));

        var es6 = template(Context.VERSION_ES6).resolve(SPEC);
        assertNotNull(es6.findCtorDesc("always"));
        assertNotNull(es6.findCtorDesc("modern"));
        assertNotNull(es6.findProtoDesc("modernProto"));
        assertNotNull(es6.findProtoDesc("alsoAlways"));
    }

    @Test
    void functionDescriptorsAreSharedBetweenConfigurations() {
        var legacy = template(Context.VERSION_1_8).resolve(SPEC);
        var es6 = template(Context.VERSION_ES6).resolve(SPEC);
        assertSame(legacy.findCtorDesc("always"), es6.findCtorDesc("always"));
        assertSame(SPEC.findCtorDesc("modern"), es6.findCtorDesc("modern"));
    }

    @Test
    void specFindsMembersOfEveryVersion() {
        assertNotNull(SPEC.findCtorDesc("modern"));
        assertNotNull(SPEC.findProtoDesc("modernProto"));
    }

    @Test
    void templateResolvesOnce() {
        var template = template(Context.VERSION_ES6);
        assertSame(template.resolve(SPEC), template.resolve(SPEC));
    }
}
