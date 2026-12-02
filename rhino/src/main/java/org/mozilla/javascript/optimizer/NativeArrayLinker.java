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
import org.mozilla.javascript.DenseArrayAccess;
import org.mozilla.javascript.NativeArray;
import org.mozilla.javascript.VarScope;

/**
 * This linker optimizes accesses to the "length" property of native arrays by delegating directly
 * to the native code. It helps in the common case that code is iterating over the length of an
 * array. It also links element reads and writes on native arrays to code which accesses elements
 * held in dense storage directly.
 */
@SuppressWarnings("AndroidJdkLibsChecker")
class NativeArrayLinker implements TypeBasedGuardingDynamicLinker {
    private static final MethodHandle DENSE_TEST;
    private static final MethodHandle DENSE_GET_INDEX;
    private static final MethodHandle DENSE_GET_ELEMENT;
    private static final MethodHandle DENSE_SET_INDEX;
    private static final MethodHandle DENSE_SET_ELEMENT;

    static {
        var lookup = MethodHandles.lookup();
        try {
            DENSE_TEST =
                    lookup.findStatic(
                            DenseArrayAccess.class,
                            "test",
                            MethodType.methodType(boolean.class, Object.class));
            DENSE_GET_INDEX =
                    lookup.findStatic(
                            DenseArrayAccess.class,
                            "getIndex",
                            MethodType.methodType(
                                    Object.class,
                                    Object.class,
                                    double.class,
                                    Context.class,
                                    VarScope.class));
            DENSE_GET_ELEMENT =
                    lookup.findStatic(
                            DenseArrayAccess.class,
                            "getElement",
                            MethodType.methodType(
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    Context.class,
                                    VarScope.class));
            DENSE_SET_INDEX =
                    lookup.findStatic(
                            DenseArrayAccess.class,
                            "setIndex",
                            MethodType.methodType(
                                    Object.class,
                                    Object.class,
                                    double.class,
                                    Object.class,
                                    Context.class,
                                    VarScope.class));
            DENSE_SET_ELEMENT =
                    lookup.findStatic(
                            DenseArrayAccess.class,
                            "setElement",
                            MethodType.methodType(
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    Context.class,
                                    VarScope.class));
        } catch (NoSuchMethodException | IllegalAccessException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @Override
    public boolean canLinkType(Class<?> type) {
        return NativeArray.class.isAssignableFrom(type);
    }

    @Override
    public GuardedInvocation getGuardedInvocation(LinkRequest req, LinkerServices svc)
            throws Exception {
        if (req.isCallSiteUnstable()) {
            return null;
        }

        ParsedOperation op = new ParsedOperation(req.getCallSiteDescriptor().getOperation());
        MethodHandle mh = null;
        MethodHandle guard = null;

        if (op.isNamespace(StandardNamespace.PROPERTY)) {
            if (op.isOperation(StandardOperation.GET, RhinoOperation.GETNOWARN)
                    && "length".equals(op.getName())) {
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                MethodType mType = req.getCallSiteDescriptor().getMethodType();
                mh = lookup.findStatic(NativeArrayLinker.class, "getLength", mType);
                guard = Guards.getInstanceOfGuard(NativeArray.class);
            } else if (!DenseArrayAccess.test(req.getReceiver())) {
                return null;
            } else if (op.isOperation(RhinoOperation.GETINDEX)) {
                mh = DENSE_GET_INDEX;
            } else if (op.isOperation(RhinoOperation.GETELEMENT)) {
                mh = DENSE_GET_ELEMENT;
            } else if (op.isOperation(RhinoOperation.SETINDEX)) {
                mh = DENSE_SET_INDEX;
            } else if (op.isOperation(RhinoOperation.SETELEMENT)) {
                mh = DENSE_SET_ELEMENT;
            }
            if (mh != null && guard == null) {
                MethodType mType = req.getCallSiteDescriptor().getMethodType();
                mh = mh.asType(mType);
                guard = Guards.asType(DENSE_TEST, mType);
            }
        }

        if (mh != null) {
            assert guard != null;
            if (DefaultLinker.DEBUG) {
                System.out.println(op + " native array operation");
            }
            return new GuardedInvocation(mh, guard);
        }

        return null;
    }

    @SuppressWarnings("unused")
    private static Object getLength(Object o, Context cx, VarScope scope) {
        long length = ((NativeArray) o).getLength();
        if (length < Integer.MAX_VALUE) {
            return (int) length;
        }
        return (double) length;
    }
}
