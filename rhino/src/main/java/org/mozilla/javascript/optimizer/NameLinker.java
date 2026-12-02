package org.mozilla.javascript.optimizer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import jdk.dynalink.StandardOperation;
import jdk.dynalink.linker.GuardedInvocation;
import jdk.dynalink.linker.LinkRequest;
import jdk.dynalink.linker.LinkerServices;
import jdk.dynalink.linker.TypeBasedGuardingDynamicLinker;
import jdk.dynalink.linker.support.Guards;
import org.mozilla.javascript.BindCache;
import org.mozilla.javascript.BindingInitCache;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.NameCache;
import org.mozilla.javascript.ScopeObject;
import org.mozilla.javascript.ScriptRuntime;
import org.mozilla.javascript.VarScope;

/**
 * This linker optimizes name lookups through scopes and global objects whose slot maps have shared
 * shapes. The call site reads the value directly from the slot map holding the name, or finds the
 * scope the name is bound to, for as long as every object on the lookup path has the same shape,
 * avoiding hash lookups.
 */
@SuppressWarnings("AndroidJdkLibsChecker")
class NameLinker implements TypeBasedGuardingDynamicLinker {
    private static final MethodHandle TEST;
    private static final MethodHandle GET;
    private static final MethodHandle GET_BOUND;
    private static final MethodHandle GET_WITH_THIS;
    private static final MethodHandle GET_WITH_THIS_OPTIONAL;
    private static final MethodHandle BIND_TEST;
    private static final MethodHandle BIND;
    private static final MethodHandle TYPEOF;
    private static final MethodHandle INIT_TEST;
    private static final MethodHandle INIT;
    private static final MethodHandle TYPEOF_UNBOUND;

    static {
        var lookup = MethodHandles.lookup();
        try {
            TEST =
                    lookup.findStatic(
                            NameCache.class,
                            "test",
                            MethodType.methodType(boolean.class, NameCache.class, VarScope.class));
            GET =
                    lookup.findStatic(
                            NameCache.class,
                            "get",
                            MethodType.methodType(
                                    Object.class, NameCache.class, VarScope.class, Context.class));
            GET_BOUND =
                    lookup.findStatic(
                            NameCache.class,
                            "getBound",
                            MethodType.methodType(
                                    Object.class, NameCache.class, VarScope.class, Context.class));
            MethodType withThis =
                    MethodType.methodType(
                            ScriptRuntime.LookupResult.class,
                            NameCache.class,
                            VarScope.class,
                            Context.class);
            GET_WITH_THIS = lookup.findStatic(NameCache.class, "getWithThis", withThis);
            GET_WITH_THIS_OPTIONAL =
                    lookup.findStatic(NameCache.class, "getWithThisOptional", withThis);
            BIND_TEST =
                    lookup.findStatic(
                            BindCache.class,
                            "test",
                            MethodType.methodType(boolean.class, BindCache.class, VarScope.class));
            BIND =
                    lookup.findStatic(
                            BindCache.class,
                            "bind",
                            MethodType.methodType(
                                    VarScope.class,
                                    BindCache.class,
                                    VarScope.class,
                                    Context.class));
            INIT_TEST =
                    lookup.findStatic(
                            BindingInitCache.class,
                            "test",
                            MethodType.methodType(
                                    boolean.class, BindingInitCache.class, VarScope.class));
            INIT =
                    lookup.findStatic(
                            BindingInitCache.class,
                            "init",
                            MethodType.methodType(
                                    Object.class,
                                    BindingInitCache.class,
                                    VarScope.class,
                                    Object.class,
                                    Context.class));
            MethodType typeOf =
                    MethodType.methodType(
                            String.class, NameCache.class, VarScope.class, Context.class);
            TYPEOF = lookup.findStatic(NameCache.class, "typeOf", typeOf);
            TYPEOF_UNBOUND =
                    lookup.findStatic(
                            BindCache.class,
                            "typeOfUnbound",
                            typeOf.changeParameterType(0, BindCache.class));
        } catch (NoSuchMethodException | IllegalAccessException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @Override
    public boolean canLinkType(Class<?> type) {
        return ScopeObject.class.isAssignableFrom(type);
    }

    @Override
    public GuardedInvocation getGuardedInvocation(LinkRequest req, LinkerServices svc) {
        if (req.isCallSiteUnstable()) {
            return null;
        }

        ParsedOperation op = new ParsedOperation(req.getCallSiteDescriptor().getOperation());
        if (!op.isNamespace(RhinoNamespace.NAME)) {
            return null;
        }
        if (op.isOperation(RhinoOperation.BIND)) {
            return getBindInvocation(req, op);
        }
        if (op.isOperation(RhinoOperation.TYPEOF)) {
            return getTypeofInvocation(req, op);
        }
        if (op.isOperation(RhinoOperation.INITLET)) {
            return getInitLetInvocation(req, op);
        }
        MethodHandle read;
        if (op.isOperation(StandardOperation.GET)) {
            read = GET;
        } else if (op.isOperation(RhinoOperation.GETBOUND)) {
            read = GET_BOUND;
        } else if (op.isOperation(RhinoOperation.GETWITHTHIS)) {
            read = GET_WITH_THIS;
        } else if (op.isOperation(RhinoOperation.GETWITHTHISOPTIONAL)) {
            read = GET_WITH_THIS_OPTIONAL;
        } else {
            return null;
        }

        NameCache cache = NameCache.create((VarScope) req.getReceiver(), op.getName());
        // The scope a name is bound to holds it itself, or through its global object.
        if (cache == null || (read == GET_BOUND && cache.getScopeDepth() != 0)) {
            return null;
        }

        MethodType mType = req.getCallSiteDescriptor().getMethodType();
        MethodHandle guard = Guards.asType(MethodHandles.insertArguments(TEST, 0, cache), mType);
        MethodHandle mh = MethodHandles.insertArguments(read, 0, cache).asType(mType);
        if (DefaultLinker.DEBUG) {
            System.out.println(
                    op
                            + ": cached name at scope depth "
                            + cache.getScopeDepth()
                            + ", object depth "
                            + cache.getObjectDepth());
        }
        return new GuardedInvocation(mh, guard);
    }

    private static GuardedInvocation getInitLetInvocation(LinkRequest req, ParsedOperation op) {
        BindingInitCache cache = BindingInitCache.create(req.getReceiver(), op.getName());
        if (cache == null) {
            return null;
        }

        MethodType mType = req.getCallSiteDescriptor().getMethodType();
        MethodHandle guard =
                Guards.asType(MethodHandles.insertArguments(INIT_TEST, 0, cache), mType);
        MethodHandle mh = MethodHandles.insertArguments(INIT, 0, cache).asType(mType);
        if (DefaultLinker.DEBUG) {
            System.out.println(op + ": cached binding initialization");
        }
        return new GuardedInvocation(mh, guard);
    }

    private static GuardedInvocation getTypeofInvocation(LinkRequest req, ParsedOperation op) {
        VarScope scope = (VarScope) req.getReceiver();
        MethodType mType = req.getCallSiteDescriptor().getMethodType();
        NameCache cache = NameCache.create(scope, op.getName());
        if (cache != null) {
            MethodHandle guard =
                    Guards.asType(MethodHandles.insertArguments(TEST, 0, cache), mType);
            MethodHandle mh = MethodHandles.insertArguments(TYPEOF, 0, cache).asType(mType);
            if (DefaultLinker.DEBUG) {
                System.out.println(
                        op
                                + ": cached name at scope depth "
                                + cache.getScopeDepth()
                                + ", object depth "
                                + cache.getObjectDepth());
            }
            return new GuardedInvocation(mh, guard);
        }

        BindCache bindCache = BindCache.create(scope, op.getName());
        if (bindCache == null || bindCache.isBound()) {
            return null;
        }
        MethodHandle guard =
                Guards.asType(MethodHandles.insertArguments(BIND_TEST, 0, bindCache), mType);
        MethodHandle mh = MethodHandles.insertArguments(TYPEOF_UNBOUND, 0, bindCache).asType(mType);
        if (DefaultLinker.DEBUG) {
            System.out.println(
                    op + ": cached unbound name at scope depth " + bindCache.getScopeDepth());
        }
        return new GuardedInvocation(mh, guard);
    }

    private static GuardedInvocation getBindInvocation(LinkRequest req, ParsedOperation op) {
        BindCache cache = BindCache.create((VarScope) req.getReceiver(), op.getName());
        if (cache == null) {
            return null;
        }

        MethodType mType = req.getCallSiteDescriptor().getMethodType();
        MethodHandle guard =
                Guards.asType(MethodHandles.insertArguments(BIND_TEST, 0, cache), mType);
        MethodHandle mh = MethodHandles.insertArguments(BIND, 0, cache).asType(mType);
        if (DefaultLinker.DEBUG) {
            System.out.println(
                    op
                            + ": cached "
                            + (cache.isBound() ? "binding" : "unbound name")
                            + " at scope depth "
                            + cache.getScopeDepth()
                            + ", object depth "
                            + cache.getObjectDepth());
        }
        return new GuardedInvocation(mh, guard);
    }
}
