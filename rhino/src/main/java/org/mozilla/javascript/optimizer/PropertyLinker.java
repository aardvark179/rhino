package org.mozilla.javascript.optimizer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import jdk.dynalink.StandardNamespace;
import jdk.dynalink.StandardOperation;
import jdk.dynalink.linker.GuardedInvocation;
import jdk.dynalink.linker.LinkRequest;
import jdk.dynalink.linker.LinkerServices;
import jdk.dynalink.linker.TypeBasedGuardingDynamicLinker;
import jdk.dynalink.linker.support.Guards;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.PropertyCache;
import org.mozilla.javascript.PropertyHasCache;
import org.mozilla.javascript.PropertySetCache;
import org.mozilla.javascript.ScriptRuntime;
import org.mozilla.javascript.ScriptableObject;
import org.mozilla.javascript.VarScope;

/**
 * This linker optimizes property reads and assignments on objects whose slot maps, and whose
 * prototypes' slot maps, have shared shapes. The call site reads or writes the value directly in
 * the slot map holding the property, or adds it using a cached shape transition, for as long as the
 * object and its prototypes have the same shapes, avoiding hash lookups.
 */
@SuppressWarnings("AndroidJdkLibsChecker")
class PropertyLinker implements TypeBasedGuardingDynamicLinker {
    private static final MethodHandle TEST;
    private static final MethodHandle GET;
    private static final MethodHandle GET_NOWARN;
    private static final MethodHandle GET_WITH_THIS;
    private static final MethodHandle GET_WITH_THIS_OPTIONAL;
    private static final MethodHandle TEST_OWN;
    private static final MethodHandle SET_OWN;
    private static final MethodHandle TEST_ADD;
    private static final MethodHandle ADD;
    private static final MethodHandle TEST_ELEMENT;
    private static final MethodHandle TEST_HAS;
    private static final MethodHandle TEST_OWN_ELEMENT;
    private static final MethodHandle TEST_ADD_ELEMENT;

    static {
        var lookup = MethodHandles.lookup();
        try {
            TEST =
                    lookup.findStatic(
                            PropertyCache.class,
                            "test",
                            MethodType.methodType(
                                    boolean.class, PropertyCache.class, Object.class));
            MethodType get =
                    MethodType.methodType(
                            Object.class,
                            PropertyCache.class,
                            Object.class,
                            Context.class,
                            VarScope.class);
            GET = lookup.findStatic(PropertyCache.class, "get", get);
            GET_NOWARN = lookup.findStatic(PropertyCache.class, "getNoWarn", get);
            MethodType withThis = get.changeReturnType(ScriptRuntime.LookupResult.class);
            GET_WITH_THIS = lookup.findStatic(PropertyCache.class, "getWithThis", withThis);
            GET_WITH_THIS_OPTIONAL =
                    lookup.findStatic(PropertyCache.class, "getWithThisOptional", withThis);
            MethodType setTest =
                    MethodType.methodType(boolean.class, PropertySetCache.class, Object.class);
            MethodType set =
                    MethodType.methodType(
                            Object.class,
                            PropertySetCache.class,
                            Object.class,
                            Object.class,
                            Context.class,
                            VarScope.class);
            TEST_OWN = lookup.findStatic(PropertySetCache.class, "testOwn", setTest);
            SET_OWN = lookup.findStatic(PropertySetCache.class, "setOwn", set);
            TEST_ADD = lookup.findStatic(PropertySetCache.class, "testAdd", setTest);
            ADD = lookup.findStatic(PropertySetCache.class, "add", set);
            TEST_ELEMENT =
                    lookup.findStatic(
                            PropertyCache.class,
                            "testElement",
                            MethodType.methodType(
                                    boolean.class,
                                    PropertyCache.class,
                                    Object.class,
                                    Object.class));
            TEST_HAS =
                    lookup.findStatic(
                            PropertyHasCache.class,
                            "test",
                            MethodType.methodType(
                                    boolean.class, PropertyHasCache.class, Object.class));
            MethodType setElementTest =
                    MethodType.methodType(
                            boolean.class, PropertySetCache.class, Object.class, Object.class);
            TEST_OWN_ELEMENT =
                    lookup.findStatic(PropertySetCache.class, "testOwnElement", setElementTest);
            TEST_ADD_ELEMENT =
                    lookup.findStatic(PropertySetCache.class, "testAddElement", setElementTest);
        } catch (NoSuchMethodException | IllegalAccessException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @Override
    public boolean canLinkType(Class<?> type) {
        return ScriptableObject.class.isAssignableFrom(type);
    }

    @Override
    public GuardedInvocation getGuardedInvocation(LinkRequest req, LinkerServices svc) {
        if (req.isCallSiteUnstable()) {
            return null;
        }

        ParsedOperation op = new ParsedOperation(req.getCallSiteDescriptor().getOperation());
        if (!op.isNamespace(StandardNamespace.PROPERTY)) {
            return null;
        }
        if (op.isOperation(StandardOperation.SET)) {
            return getSetInvocation(req, op);
        }
        if (op.isOperation(RhinoOperation.HAS)) {
            return getHasInvocation(req, op);
        }
        if (op.isOperation(RhinoOperation.GETELEMENT)) {
            return getElementInvocation(req, op, GET_NOWARN);
        }
        if (op.isOperation(RhinoOperation.GETELEMENTWITHTHIS)) {
            return getElementInvocation(req, op, GET_WITH_THIS);
        }
        if (op.isOperation(RhinoOperation.GETELEMENTWITHTHISOPTIONAL)) {
            return getElementInvocation(req, op, GET_WITH_THIS_OPTIONAL);
        }
        if (op.isOperation(RhinoOperation.SETELEMENT)) {
            return getSetElementInvocation(req, op);
        }
        MethodHandle read;
        if (op.isOperation(StandardOperation.GET)) {
            read = GET;
        } else if (op.isOperation(RhinoOperation.GETNOWARN)) {
            read = GET_NOWARN;
        } else if (op.isOperation(RhinoOperation.GETWITHTHIS)) {
            read = GET_WITH_THIS;
        } else if (op.isOperation(RhinoOperation.GETWITHTHISOPTIONAL)) {
            read = GET_WITH_THIS_OPTIONAL;
        } else {
            return null;
        }

        PropertyCache cache = PropertyCache.create(req.getReceiver(), op.getName());
        if (cache == null) {
            return null;
        }

        MethodType mType = req.getCallSiteDescriptor().getMethodType();
        MethodHandle guard = Guards.asType(MethodHandles.insertArguments(TEST, 0, cache), mType);
        MethodHandle mh = MethodHandles.insertArguments(read, 0, cache).asType(mType);
        if (DefaultLinker.DEBUG) {
            System.out.println(
                    op + ": cached property at prototype depth " + cache.getPrototypeDepth());
        }
        return new GuardedInvocation(mh, guard);
    }

    private static GuardedInvocation getHasInvocation(LinkRequest req, ParsedOperation op) {
        PropertyHasCache cache = PropertyHasCache.create(req.getReceiver(), op.getName());
        if (cache == null) {
            return null;
        }

        MethodType mType = req.getCallSiteDescriptor().getMethodType();
        MethodHandle guard =
                Guards.asType(MethodHandles.insertArguments(TEST_HAS, 0, cache), mType);
        MethodHandle mh =
                MethodHandles.dropArguments(
                        MethodHandles.constant(boolean.class, cache.isFound()),
                        0,
                        mType.parameterList());
        if (DefaultLinker.DEBUG) {
            System.out.println(
                    op
                            + ": cached "
                            + (cache.isFound() ? "presence" : "absence")
                            + " at prototype depth "
                            + cache.getPrototypeDepth());
        }
        return new GuardedInvocation(mh, guard);
    }

    private static GuardedInvocation getElementInvocation(
            LinkRequest req, ParsedOperation op, MethodHandle read) {
        Object[] args = req.getArguments();
        PropertyCache cache = PropertyCache.createForElement(args[0], args[1]);
        if (cache == null) {
            return null;
        }

        MethodType mType = req.getCallSiteDescriptor().getMethodType();
        MethodHandle guard =
                Guards.asType(MethodHandles.insertArguments(TEST_ELEMENT, 0, cache), mType);
        MethodHandle mh =
                MethodHandles.dropArguments(
                                MethodHandles.insertArguments(read, 0, cache), 1, Object.class)
                        .asType(mType);
        if (DefaultLinker.DEBUG) {
            System.out.println(
                    op + ": cached element at prototype depth " + cache.getPrototypeDepth());
        }
        return new GuardedInvocation(mh, guard);
    }

    private static GuardedInvocation getSetElementInvocation(LinkRequest req, ParsedOperation op) {
        Object[] args = req.getArguments();
        PropertySetCache cache = PropertySetCache.createForElement(args[0], args[1]);
        if (cache == null) {
            return null;
        }

        boolean own = cache.getKind() == PropertySetCache.OWN;
        MethodType mType = req.getCallSiteDescriptor().getMethodType();
        MethodHandle guard =
                Guards.asType(
                        MethodHandles.insertArguments(
                                own ? TEST_OWN_ELEMENT : TEST_ADD_ELEMENT, 0, cache),
                        mType);
        MethodHandle mh =
                MethodHandles.dropArguments(
                                MethodHandles.insertArguments(own ? SET_OWN : ADD, 0, cache),
                                1,
                                Object.class)
                        .asType(mType);
        if (DefaultLinker.DEBUG) {
            System.out.println(
                    op
                            + ": cached element "
                            + (own ? "assignment" : "addition")
                            + " at prototype depth "
                            + cache.getPrototypeDepth());
        }
        return new GuardedInvocation(mh, guard);
    }

    private static GuardedInvocation getSetInvocation(LinkRequest req, ParsedOperation op) {
        PropertySetCache cache = PropertySetCache.create(req.getReceiver(), op.getName());
        if (cache == null) {
            return null;
        }

        boolean own = cache.getKind() == PropertySetCache.OWN;
        MethodType mType = req.getCallSiteDescriptor().getMethodType();
        MethodHandle guard =
                Guards.asType(
                        MethodHandles.insertArguments(own ? TEST_OWN : TEST_ADD, 0, cache), mType);
        MethodHandle mh =
                MethodHandles.insertArguments(own ? SET_OWN : ADD, 0, cache).asType(mType);
        if (DefaultLinker.DEBUG) {
            System.out.println(
                    op
                            + ": cached property "
                            + (own ? "assignment" : "addition")
                            + " at prototype depth "
                            + cache.getPrototypeDepth());
        }
        return new GuardedInvocation(mh, guard);
    }
}
