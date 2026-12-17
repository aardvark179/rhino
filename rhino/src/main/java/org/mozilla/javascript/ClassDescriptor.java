package org.mozilla.javascript;

import static org.mozilla.javascript.BuiltInDescriptor.builtInDesc;
import static org.mozilla.javascript.ScriptableObject.DONTENUM;
import static org.mozilla.javascript.ScriptableObject.PERMANENT;
import static org.mozilla.javascript.ScriptableObject.READONLY;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.mozilla.javascript.ScriptableObject.LambdaGetterFunction;
import org.mozilla.javascript.ScriptableObject.LambdaSetterFunction;

/**
 * A descriptor for a constructor and its prototype methods which can then be used to build a real
 * constructor function and prototype during standard object initialisation. This should be built by
 * creating a {@link Builder} and using the methods there to declare the required methods. This
 * should normally be done once during static initialisation of a class, as a {@link ClassSpec}, and
 * then utilised when initialising within a scope.
 *
 * <p>For example:
 *
 * <pre>
 * final class NativeBoolean extends ScriptableObject {
 *   private static final String CLASS_NAME = "Boolean";
 *
 *   private static final ClassSpec<NativeBoolean> SPEC;
 *
 *   static {
 *       SPEC =
 *               new ClassDescriptor.Builder<NativeBoolean>(
 *                               CLASS_NAME,
 *                               1,
 *                               NativeBoolean::js_constructorFunc,
 *                               NativeBoolean::js_constructor)
 *                       .withMethod(PROTO, "toString", 0, NativeBoolean::js_toString)
 *                       .withMethod(PROTO, "toSource", 0, NativeBoolean::js_toSource)
 *                       .withMethod(PROTO, "valueOf", 0, NativeBoolean::js_valueOf)
 *                       .buildSpec();
 *   }
 *
 *   static JSFunction init(InitContext ic, VarScope scope) {
 *       // Boolean is an unusual object in that the prototype is itself a Boolean
 *       return ic.resolve(SPEC).buildConstructor(ic, scope, new NativeBoolean(false));
 *   }
 * </pre>
 *
 * A member which only exists from some language version is declared after {@link
 * Builder#fromVersion(int)}, and the {@link ClassSpec} is resolved into the descriptor for a
 * configuration by {@link InitContext#resolve(ClassSpec)}.
 *
 * <p>Properties can be defined using the {@link Builder#withProp(Destination, String,
 * LambdaGetterFunction, LambdaSetterFunction, int)} and the others with similar names. These either
 * take lambda getter and setter functions which will be converted into function objects at the
 * point the context is initialised, or take {@link ValueCreator}s which can populate a value
 * descriptor.
 *
 * <p>Convenience methods are provided to create aliases of properties ({@link
 * Builder#aliss(String)}) and simple values which are truly independent of the context ({@link
 * Builder#value(Object)}), along with variants that also accept attribute flags. More complex cases
 * can be handled by methods similar to {@link NativeArray#makeUnscopables(Context, VarScope,
 * ScriptableObject)}.
 */
public class ClassDescriptor<T extends ScriptableObject> {

    /**
     * Holds the information required to turn a function descriptor into a property on an object or
     * scope.
     */
    abstract static class Gated {
        int minVersion;
    }

    static class FuncPropDesc<T extends ScriptableObject> extends Gated {
        final Object name;
        final JSDescriptor<JSFunction> funcDesc;
        final int attributes;
        final int stdAttrs;

        FuncPropDesc(Object name, JSDescriptor<JSFunction> funcDesc, int attributes, int stdAttrs) {
            this.name = name;
            this.funcDesc = funcDesc;
            this.attributes = attributes;
            this.stdAttrs = stdAttrs;
        }

        SlotDescriptor<?, Scriptable, T> makeSlotDescriptor() {
            return new SimpleDescriptor<>(name, 0, (short) attributes);
        }

        JSFunction create(VarScope scope, Scriptable functionPrototype, ContextTemplate template) {
            return newFunction(scope, funcDesc, functionPrototype, stdAttrs, template);
        }
    }

    private static JSFunction newFunction(
            VarScope scope,
            JSDescriptor<JSFunction> desc,
            Scriptable functionPrototype,
            int stdAttrs,
            ContextTemplate template) {
        return new JSFunction(
                scope,
                desc,
                functionPrototype,
                BaseFunction.standardMaps(stdAttrs)[template.functionMapVariant()],
                template.isThreadSafe());
    }

    abstract static class PropDesc<T extends ScriptableObject> extends Gated {
        final Object name;
        final int attributes;

        PropDesc(Object name, int attributes) {
            this.name = name;
            this.attributes = attributes;
        }

        abstract void makeProp(Context cx, VarScope scope, ScriptableObject object);

        abstract SlotDescriptor<?, Scriptable, T> makeSlotDescriptor();
    }

    static class LambdaGetSetPropDesc<T extends ScriptableObject> extends PropDesc<T> {
        private final ScriptableObject.LambdaGetterFunction getter;
        private final ScriptableObject.LambdaSetterFunction setter;

        LambdaGetSetPropDesc(
                Object name,
                ScriptableObject.LambdaGetterFunction getter,
                ScriptableObject.LambdaSetterFunction setter,
                int attributes) {
            super(name, attributes);
            this.getter = getter;
            this.setter = setter;
        }

        @Override
        void makeProp(Context cx, VarScope scope, ScriptableObject obj) {
            if (name instanceof String) {
                obj.defineProperty(cx, scope, (String) name, getter, setter, attributes);
            } else {
                obj.defineProperty(cx, scope, (SymbolKey) name, getter, setter, attributes);
            }
        }

        SlotDescriptor<?, Scriptable, T> makeSlotDescriptor() {
            return new LambdaAccessorDescriptor<>(name, 0, getter, setter, (short) attributes);
        }
    }

    static class BuiltInPropDesc<T extends ScriptableObject> extends PropDesc<T> {
        private final BuiltInDescriptor<T> desc;

        BuiltInPropDesc(Object name, BuiltInDescriptor.Getter<T> getter, int attributes) {
            super(name, attributes);
            desc = builtInDesc(name, getter, attributes);
        }

        BuiltInPropDesc(
                Object name,
                BuiltInDescriptor.Getter<T> getter,
                BuiltInDescriptor.Setter<T> setter,
                int attributes) {
            super(name, attributes);
            desc = builtInDesc(name, getter, setter, attributes);
        }

        BuiltInPropDesc(
                Object name,
                BuiltInDescriptor.Getter<T> getter,
                BuiltInDescriptor.Setter<T> setter,
                BuiltInDescriptor.AttributeSetter<T> attrUpdater,
                int attributes) {
            super(name, attributes);
            desc = builtInDesc(name, getter, setter, attrUpdater, attributes);
        }

        BuiltInPropDesc(
                Object name,
                BuiltInDescriptor.Getter<T> getter,
                BuiltInDescriptor.Setter<T> setter,
                BuiltInDescriptor.AttributeSetter<T> attrUpdater,
                BuiltInDescriptor.PropDescriptionSetter<T> propDescSetter,
                int attributes) {
            super(name, attributes);
            desc = builtInDesc(name, getter, setter, attrUpdater, propDescSetter, attributes);
        }

        @Override
        @SuppressWarnings("unchecked")
        void makeProp(Context cx, VarScope scope, ScriptableObject obj) {
            obj.getMap().add(obj, desc.createSlot(null, (T) obj, attributes));
        }

        SlotDescriptor<?, Scriptable, T> makeSlotDescriptor() {
            return desc;
        }
    }

    public interface ValueCreator {
        PropertyDescriptor apply(Context cx, VarScope scope, ScriptableObject obj);
    }

    /** A value which is the same in every scope, made by {@link Builder#value(Object, int)}. */
    private static final class ConstantValue implements ValueCreator {
        final Object value;
        final int attributes;

        ConstantValue(Object value, int attributes) {
            this.value = value;
            this.attributes = attributes;
        }

        @Override
        public PropertyDescriptor apply(Context cx, VarScope scope, ScriptableObject obj) {
            return new PropertyDescriptor(value, attributes, true);
        }
    }

    /** A copy of another property's value, made by {@link Builder#alias(String, int)}. */
    private static final class Alias implements ValueCreator {
        final String original;
        final int attributes;

        Alias(String original, int attributes) {
            this.original = original;
            this.attributes = attributes;
        }

        @Override
        public PropertyDescriptor apply(Context cx, VarScope scope, ScriptableObject obj) {
            return new PropertyDescriptor(obj.get(original, obj), attributes, true);
        }
    }

    static class CreateValuePropDesc<T extends ScriptableObject> extends PropDesc<T> {
        final ValueCreator creator;

        CreateValuePropDesc(Object name, ValueCreator creator) {
            super(name, 0);
            this.creator = creator;
        }

        @Override
        void makeProp(Context cx, VarScope scope, ScriptableObject obj) {
            if (name instanceof String) {
                obj.defineOwnProperty(cx, name, creator.apply(cx, scope, obj), false);
            } else {
                obj.defineOwnProperty(cx, name, creator.apply(cx, scope, obj), false);
            }
        }

        SlotDescriptor<?, Scriptable, T> makeSlotDescriptor() {
            return null;
        }
    }

    private final JSDescriptor<JSFunction> ctorDesc;
    private final int protoAttrs;
    private final List<FuncPropDesc<JSFunction>> ctorDescs;
    private final List<PropDesc<JSFunction>> ctorProps;
    private final List<FuncPropDesc<T>> protoDescs;
    private final List<PropDesc<T>> protoProps;
    private final CompactDescriptorMap<Scriptable, JSFunction> ctorMap;
    private final CompactDescriptorMap<Scriptable, T> protoMap;
    private final Layouts ctorLayouts = new Layouts();
    // The function map a constructor starts from, and that map with its prototype property.
    private volatile CompactDescriptorMap<?, ?>[] ctorStart;
    private final Layouts protoLayouts = new Layouts();

    private ClassDescriptor(
            JSDescriptor<JSFunction> ctorDesc,
            int protoAttrs,
            List<FuncPropDesc<JSFunction>> ctorDescs,
            List<PropDesc<JSFunction>> ctorProps,
            List<FuncPropDesc<T>> protoDescs,
            List<PropDesc<T>> protoProps,
            CompactDescriptorMap<Scriptable, JSFunction> ctorMap,
            CompactDescriptorMap<Scriptable, T> protoMap) {
        this.ctorDesc = ctorDesc;
        this.protoAttrs = protoAttrs;
        this.ctorDescs = ctorDescs;
        this.ctorProps = ctorProps;
        this.protoDescs = protoDescs;
        this.protoProps = protoProps;
        this.ctorMap = ctorMap;
        this.protoMap = protoMap;
    }

    /**
     * The map an object reaches by adding a run of members to {@code base}, with where each
     * function goes in the values and the holders of the properties that make their own values.
     */
    private static final class Layout {
        final CompactDescriptorMap<?, ?> base;
        final CompactDescriptorMap<?, ?> target;
        final int[] funcOffsets;
        final DescriptorHolder<?, ?>[] propHolders;
        final int propCount;
        // Values filled in order: a constant when the source is -1, otherwise a copy.
        final int[] fillOffsets;
        final int[] fillSources;
        final Object[] fillValues;

        Layout(
                CompactDescriptorMap<?, ?> base,
                CompactDescriptorMap<?, ?> target,
                int[] funcOffsets,
                DescriptorHolder<?, ?>[] propHolders,
                int propCount,
                int[] fillOffsets,
                int[] fillSources,
                Object[] fillValues) {
            this.base = base;
            this.target = target;
            this.funcOffsets = funcOffsets;
            this.propHolders = propHolders;
            this.propCount = propCount;
            this.fillOffsets = fillOffsets;
            this.fillSources = fillSources;
            this.fillValues = fillValues;
        }
    }

    /** The layouts computed so far, by the map they start from. */
    private static final class Layouts {
        private static final int MAX = 4;
        private volatile Layout[] entries = new Layout[0];

        Layout find(CompactDescriptorMap<?, ?> base) {
            for (var l : entries) {
                if (l.base == base) {
                    return l;
                }
            }
            return null;
        }

        void add(Layout layout) {
            var current = entries;
            Layout[] next;
            if (current.length < MAX) {
                next = Arrays.copyOf(current, current.length + 1);
                next[current.length] = layout;
            } else {
                next = new Layout[MAX];
                System.arraycopy(current, 1, next, 0, MAX - 1);
                next[MAX - 1] = layout;
            }
            entries = next;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Layout computeLayout(
            CompactDescriptorMap base,
            List<? extends FuncPropDesc<?>> funcs,
            List<? extends PropDesc<?>> props) {
        var names = new HashMap<Object, Boolean>();
        var builder = CompactDescriptorMap.Builder.startingWith(base);
        for (var f : funcs) {
            if (names.put(f.name, true) != null || base.query(f.name, 0) != null) {
                return null;
            }
            builder.withDescriptor(f.makeSlotDescriptor());
        }
        var descs = new ArrayList<SlotDescriptor<?, ?, ?>>();
        var fills = new ArrayList<CreateValuePropDesc<?>>();
        int propCount = 0;
        for (var p : props) {
            SlotDescriptor<?, ?, ?> d;
            if (p instanceof CreateValuePropDesc) {
                var creator = ((CreateValuePropDesc<?>) p).creator;
                if (creator instanceof ConstantValue) {
                    d =
                            new SimpleDescriptor<>(
                                    p.name, 0, (short) ((ConstantValue) creator).attributes);
                } else if (creator instanceof Alias
                        && isPlainValue(base, names, ((Alias) creator).original)) {
                    d = new SimpleDescriptor<>(p.name, 0, (short) ((Alias) creator).attributes);
                } else {
                    break;
                }
                fills.add((CreateValuePropDesc<?>) p);
            } else {
                d = p.makeSlotDescriptor();
                if (d == null) {
                    break;
                }
                descs.add(d);
            }
            if (names.put(p.name, d.isPlainValue()) != null || base.query(p.name, 0) != null) {
                return null;
            }
            builder.withDescriptor(d);
            propCount++;
        }
        var target = builder.build();
        var funcOffsets = new int[funcs.size()];
        for (int i = 0; i < funcOffsets.length; i++) {
            funcOffsets[i] = target.query(funcs.get(i).name, 0).getOffset();
        }
        var propHolders = new DescriptorHolder<?, ?>[descs.size()];
        for (int i = 0; i < propHolders.length; i++) {
            propHolders[i] = target.query(descs.get(i).getName(), 0);
        }
        var fillOffsets = new int[fills.size()];
        var fillSources = new int[fills.size()];
        var fillValues = new Object[fills.size()];
        for (int i = 0; i < fillOffsets.length; i++) {
            var p = fills.get(i);
            fillOffsets[i] = target.query(p.name, 0).getOffset();
            if (p.creator instanceof ConstantValue) {
                fillSources[i] = -1;
                fillValues[i] = ((ConstantValue) p.creator).value;
            } else {
                fillSources[i] = target.query(((Alias) p.creator).original, 0).getOffset();
            }
        }
        return new Layout(
                base,
                target,
                funcOffsets,
                propHolders,
                propCount,
                fillOffsets,
                fillSources,
                fillValues);
    }

    /** Whether {@code name} is a plain value already in {@code base} or added before it. */
    private static boolean isPlainValue(
            CompactDescriptorMap<?, ?> base, Map<Object, Boolean> added, String name) {
        var holder = base.query(name, 0);
        if (holder != null) {
            return holder.getDescriptor().isPlainValue();
        }
        return Boolean.TRUE.equals(added.get(name));
    }

    /**
     * Adds {@code funcs} and the leading properties of {@code props} which have fixed descriptors
     * to {@code obj} by installing a precomputed map. Returns how many of {@code props} were added,
     * or -1 if {@code obj}'s map is not one a layout can start from, so nothing was added.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static int installLayout(
            ScriptableObject obj,
            Layouts layouts,
            List<? extends FuncPropDesc<?>> funcs,
            List<? extends PropDesc<?>> props,
            VarScope scope,
            Scriptable functionPrototype,
            ContextTemplate template) {
        if (obj instanceof IdScriptableObject || !(obj.getMap() instanceof CompactSlotMap)) {
            return -1;
        }
        var map = (CompactSlotMap) obj.getMap();
        var base = map.getDescriptors();
        if (base.isPrivate()) {
            return -1;
        }
        var layout = layouts.find(base);
        if (layout == null) {
            layout = computeLayout(base, funcs, props);
            if (layout == null) {
                return -1;
            }
            layouts.add(layout);
        }
        var values = Arrays.copyOf(map.getValues(), layout.target.getStorageSize());
        for (int i = 0; i < layout.funcOffsets.length; i++) {
            values[layout.funcOffsets[i]] = funcs.get(i).create(scope, functionPrototype, template);
        }
        for (int i = 0; i < layout.fillOffsets.length; i++) {
            int source = layout.fillSources[i];
            values[layout.fillOffsets[i]] = source < 0 ? layout.fillValues[i] : values[source];
        }
        var newMap =
                SlotMapOwner.createSlotMap(
                        (CompactDescriptorMap) layout.target,
                        obj,
                        values,
                        map instanceof ThreadSafeCompactSlotMap);
        for (var h : layout.propHolders) {
            h.getDescriptor().populateValues(scope, (DescriptorHolder) h, newMap);
        }
        obj.setMap(newMap);
        return layout.propCount;
    }

    private static void putFunctions(
            ScriptableObject obj,
            List<? extends FuncPropDesc<?>> funcs,
            VarScope scope,
            Scriptable functionPrototype,
            ContextTemplate template) {
        for (var e : funcs) {
            var f = e.create(scope, functionPrototype, template);
            if (e.name instanceof String) {
                obj.put((String) e.name, obj, f);
                obj.setAttributes((String) e.name, e.attributes);
            } else {
                obj.put((SymbolKey) e.name, obj, f);
                obj.setAttributes((SymbolKey) e.name, e.attributes);
            }
        }
    }

    /**
     * As {@link #addMembers}, for a global whose definitions are being staged: members are staged
     * until one cannot be, and the rest are added as usual.
     */
    @SuppressWarnings("unchecked")
    private static void stageMembers(
            Context cx,
            ScriptableObject obj,
            List<? extends FuncPropDesc<?>> funcs,
            List<? extends PropDesc<?>> props,
            VarScope scope,
            Scriptable functionPrototype,
            ContextTemplate template) {
        var staging = (GlobalStaging) obj.getMap();
        boolean staged = true;
        for (var e : funcs) {
            var f = e.create(scope, functionPrototype, template);
            if (staged && staging.stage(e.makeSlotDescriptor(), f)) {
                continue;
            }
            staged = false;
            if (e.name instanceof String) {
                obj.put((String) e.name, obj, f);
                obj.setAttributes((String) e.name, e.attributes);
            } else {
                obj.put((SymbolKey) e.name, obj, f);
                obj.setAttributes((SymbolKey) e.name, e.attributes);
            }
        }
        for (var p : props) {
            if (staged
                    && p instanceof CreateValuePropDesc
                    && ((CreateValuePropDesc<?>) p).creator instanceof ConstantValue) {
                var constant = (ConstantValue) ((CreateValuePropDesc<?>) p).creator;
                if (staging.stage(
                        new SimpleDescriptor<>(p.name, 0, (short) constant.attributes),
                        constant.value)) {
                    continue;
                }
            }
            staged = false;
            p.makeProp(cx, scope, obj);
        }
    }

    /** Adds {@code funcs} and {@code props} to {@code obj}, in order. */
    private static void addMembers(
            Context cx,
            ScriptableObject obj,
            Layouts layouts,
            List<? extends FuncPropDesc<?>> funcs,
            List<? extends PropDesc<?>> props,
            VarScope scope,
            Scriptable functionPrototype,
            ContextTemplate template) {
        if (obj.getMap() instanceof GlobalStaging) {
            stageMembers(cx, obj, funcs, props, scope, functionPrototype, template);
            return;
        }
        int done = installLayout(obj, layouts, funcs, props, scope, functionPrototype, template);
        if (done < 0) {
            putFunctions(obj, funcs, scope, functionPrototype, template);
            done = 0;
        }
        for (int i = done; i < props.size(); i++) {
            props.get(i).makeProp(cx, scope, obj);
        }
    }

    @SuppressWarnings("unchecked")
    private CompactDescriptorMap<Scriptable, BaseFunction> ctorStartingMap(
            CompactDescriptorMap<Scriptable, BaseFunction> functionMap) {
        var start = ctorStart;
        if (start != null && start[0] == functionMap) {
            return (CompactDescriptorMap<Scriptable, BaseFunction>) start[1];
        }
        var map = BaseFunction.withPrototypeProperty(functionMap, protoAttrs);
        ctorStart = new CompactDescriptorMap<?, ?>[] {functionMap, map};
        return map;
    }

    private static final SimpleDescriptor<Scriptable, ScriptableObject> CONSTRUCTOR_DESCRIPTOR =
            new SimpleDescriptor<>("constructor", 0, (short) DONTENUM);

    /** Defines {@code proto.constructor}, not enumerable, as {@code ctor}. */
    private static void addConstructorProperty(ScriptableObject proto, JSFunction ctor) {
        if (proto instanceof IdScriptableObject || proto.getMap().query("constructor", 0) != null) {
            proto.put("constructor", proto, ctor);
            proto.setAttributes("constructor", DONTENUM);
            return;
        }
        var slot = CONSTRUCTOR_DESCRIPTOR.createSlot(null, proto, DONTENUM);
        slot.setRawValue(ctor);
        proto.getMap().add(proto, slot);
    }

    /** Build a constructor from this descriptor, sealing it if {@code ic} says so. */
    public JSFunction buildConstructor(InitContext ic, VarScope scope, ScriptableObject proto) {
        return buildConstructor(ic, scope, proto, (c, f) -> {}, (c, s) -> {});
    }

    /**
     * As {@link #buildConstructor(Context, VarScope, ScriptableObject, boolean, BiConsumer)},
     * sealing if {@code ic} says so.
     */
    public JSFunction buildConstructor(
            InitContext ic,
            VarScope scope,
            ScriptableObject proto,
            BiConsumer<Context, JSFunction> customStep) {
        return buildConstructor(ic, scope, proto, (c, f) -> {}, customStep);
    }

    /**
     * As {@link #buildConstructor(Context, VarScope, ScriptableObject, boolean, BiConsumer,
     * BiConsumer)}, sealing if {@code ic} says so.
     */
    public JSFunction buildConstructor(
            InitContext ic,
            VarScope scope,
            ScriptableObject proto,
            BiConsumer<Context, JSFunction> createdStep,
            BiConsumer<Context, JSFunction> customStep) {
        var cx = ic.getContext();
        var template = ic.getTemplate();
        var functionMap =
                BaseFunction.standardMaps(DONTENUM | READONLY)[template.functionMapVariant()];
        if (proto != null) {
            functionMap = ctorStartingMap(functionMap);
        }
        var ctor =
                new JSFunction(
                        scope,
                        ctorDesc,
                        ScriptableObject.getFunctionPrototype(scope),
                        functionMap,
                        template.isThreadSafe());

        if (proto != null) {
            ctor.initPrototypeProperty(proto, protoAttrs);
            addConstructorProperty(proto, ctor);
        }
        createdStep.accept(cx, ctor);

        var functionPrototype = ScriptableObject.getFunctionPrototype(scope);
        addMembers(cx, ctor, ctorLayouts, ctorDescs, ctorProps, scope, functionPrototype, template);

        if (proto != null) {
            var objProto = ScriptableObject.getObjectPrototype(scope);
            if (proto != objProto) {
                proto.setPrototype(objProto);
            }
            addMembers(
                    cx,
                    proto,
                    protoLayouts,
                    protoDescs,
                    protoProps,
                    scope,
                    functionPrototype,
                    template);
        }

        customStep.accept(cx, ctor);
        if (ic.isSealed()) {
            ctor.sealObject();
            if (proto != null) {
                proto.sealObject();
            }
        }
        return ctor;
    }

    public ScriptableObject populateGlobal(
            InitContext ic, VarScope scope, ScriptableObject global) {
        var cx = ic.getContext();
        var template = ic.getTemplate();
        var objProto = ScriptableObject.getObjectPrototype(scope);
        global.setPrototype(objProto);
        var functionPrototype = ScriptableObject.getFunctionPrototype(scope);
        addMembers(
                cx, global, ctorLayouts, ctorDescs, ctorProps, scope, functionPrototype, template);
        if (ic.isSealed()) {
            global.sealObject();
        }
        return global;
    }

    /** Build a constructor from this descriptor. */
    public JSFunction buildConstructor(
            Context cx, VarScope scope, ScriptableObject proto, boolean sealed) {
        return buildConstructor(cx, scope, proto, sealed, (c, s) -> {});
    }

    public ScriptableObject populateGlobal(
            Context cx, VarScope scope, ScriptableObject global, boolean sealed) {
        return populateGlobal(InitContext.forContext(cx, sealed), scope, global);
    }

    /**
     * Build a constructor from this descriptor. The customStep will be called just before the
     * objects would be sealed.
     */
    public JSFunction buildConstructor(
            Context cx,
            VarScope scope,
            ScriptableObject proto,
            boolean sealed,
            BiConsumer<Context, JSFunction> customStep) {
        return buildConstructor(cx, scope, proto, sealed, (c, f) -> {}, customStep);
    }

    /**
     * Build a constructor from this descriptor. The createdStep will be called once the constructor
     * and its prototype property exist, before any methods or properties are added, and the
     * customStep will be called just before the objects would be sealed.
     */
    public JSFunction buildConstructor(
            Context cx,
            VarScope scope,
            ScriptableObject proto,
            boolean sealed,
            BiConsumer<Context, JSFunction> createdStep,
            BiConsumer<Context, JSFunction> customStep) {
        return buildConstructor(
                InitContext.forContext(cx, sealed), scope, proto, createdStep, customStep);
    }

    public JSDescriptor<JSFunction> findProtoDesc(Object name) {
        for (var d : protoDescs) {
            if (name.equals(d.name)) {
                return d.funcDesc;
            }
        }
        return null;
    }

    public JSDescriptor<JSFunction> findCtorDesc(Object name) {
        for (var d : ctorDescs) {
            if (name.equals(d.name)) {
                return d.funcDesc;
            }
        }
        return null;
    }

    public JSDescriptor<JSFunction> ctorDesc() {
        return ctorDesc;
    }

    /**
     * Enum indicating the destination for an operation. CTOR indicates the constructor, and PROTO
     * indicates the proto.
     */
    public enum Destination {
        CTOR {
            @Override
            public Props<JSFunction> get(Builder<?> builder) {
                return builder.ctorProps;
            }
        },
        PROTO {
            @Override
            public Props<?> get(Builder<?> builder) {
                return builder.protoProps;
            }
        };

        public abstract Props<?> get(Builder<?> builder);
    }

    static class Props<O extends ScriptableObject> {
        final List<FuncPropDesc<O>> funcs = new ArrayList<>();
        final List<PropDesc<O>> props = new ArrayList<>();
        final List<Gated> entries = new ArrayList<>();
        final CompactDescriptorMap.Builder<Scriptable, O> map;
        int minVersion;

        Props() {
            map = new CompactDescriptorMap.Builder<>();
        }

        void addFunction(FuncPropDesc<O> func) {
            func.minVersion = minVersion;
            addEntry(func);
        }

        void addProp(PropDesc<O> prop) {
            prop.minVersion = minVersion;
            addEntry(prop);
        }

        @SuppressWarnings("unchecked")
        private void addEntry(Gated entry) {
            entries.add(entry);
            SlotDescriptor<?, Scriptable, O> descriptor;
            if (entry instanceof FuncPropDesc) {
                var func = (FuncPropDesc<O>) entry;
                funcs.add(func);
                descriptor = func.makeSlotDescriptor();
            } else {
                var prop = (PropDesc<O>) entry;
                props.add(prop);
                descriptor = prop.makeSlotDescriptor();
            }
            if (descriptor != null) {
                map.withDescriptor(descriptor);
            }
        }

        /** The entries which apply to {@code version}, in their original order. */
        Props<O> forVersion(int version) {
            var result = new Props<O>();
            for (var entry : entries) {
                if (entry.minVersion <= version) {
                    result.addEntry(entry);
                }
            }
            return result;
        }
    }

    /**
     * A builder for creating class descriptors. Usually created during static initialisation
     * methods can be added before finally calling {@link Builder#build()} to create the final
     * descriptor.
     */
    public static class Builder<P extends ScriptableObject> {
        private final JSDescriptor<JSFunction> ctor;
        private final int protoAttrs;
        private final Props<JSFunction> ctorProps = new Props<>();
        private final Props<P> protoProps = new Props<>();

        public Builder(String name) {
            this.ctor = null;
            this.protoAttrs = DONTENUM | READONLY | PERMANENT;
        }

        public Builder(SymbolKey name) {
            this.ctor = null;
            this.protoAttrs = DONTENUM | READONLY | PERMANENT;
        }

        /**
         * Create a builder for a constructor with the standard attributes for a built in EcmaScript
         * class that can only be called as a constructor.
         *
         * @param name the constructor's name
         * @param length the constructor's length property
         * @param ctor should usually be a static method reference that can be cast as a {@link
         *     JSCodeExec<JSFunction>}
         */
        public Builder(String name, int length, BuiltInJSCodeExec<JSFunction> ctor) {
            this.ctor = buildDescriptor(name, length, JSCode.NOT_CALLABLE, buildOptJSCode(ctor));
            this.protoAttrs = DONTENUM | READONLY | PERMANENT;
        }

        public Builder(SymbolKey name, int length, BuiltInJSCodeExec<JSFunction> ctor) {
            this.ctor = buildDescriptor(name, length, JSCode.NOT_CALLABLE, buildOptJSCode(ctor));
            this.protoAttrs = DONTENUM | READONLY | PERMANENT;
        }

        /**
         * Create a builder for a constructor with non-standard attributes that can only be called
         * as a constructor.
         *
         * @param name the constructor's name
         * @param length the constructor's length property
         * @param ctor should usually be a static method reference that can be cast as a {@link
         *     JSCodeExec<JSFunction>}
         * @param protoAttrs the attributes for the constructor's prototype property
         */
        public Builder(
                String name, int length, BuiltInJSCodeExec<JSFunction> ctor, int protoAttrs) {
            this.ctor = buildDescriptor(name, length, buildOptJSCode(ctor));
            this.protoAttrs = protoAttrs;
        }

        /**
         * Create a builder for a constructor with the standard attributes for a built in EcmaScript
         * class that can be called as either a constructor of as a functio., which may have
         * different behaviours.
         *
         * @param name the constructor's name
         * @param length the constructor's length property
         * @param call should usually be a static method reference that can be cast as a {@link
         *     JSCodeExec<JSFunction>}. This is what will be executed if the constructor is used as
         *     a normal function.
         * @param construct should usually be a static method reference that can be cast as a {@link
         *     JSCodeExec<JSFunction>} This is what will be executed if the constructor is used as a
         *     constructor.
         */
        public Builder(
                String name,
                int length,
                BuiltInJSCodeExec<JSFunction> call,
                BuiltInJSCodeExec<JSFunction> construct) {
            this(name, length, call, construct, READONLY | DONTENUM | PERMANENT);
        }

        public Builder(
                SymbolKey name,
                int length,
                BuiltInJSCodeExec<JSFunction> call,
                BuiltInJSCodeExec<JSFunction> construct) {
            this(name, length, call, construct, READONLY | DONTENUM | PERMANENT);
        }

        public Builder(
                SymbolKey name,
                String ctorName,
                int length,
                BuiltInJSCodeExec<JSFunction> call,
                BuiltInJSCodeExec<JSFunction> construct) {
            this(name, ctorName, length, call, construct, READONLY | DONTENUM | PERMANENT);
        }

        /**
         * Create a builder for a constructor with the standard attributes that can be called as
         * either a constructor of as a functio., which may have different behaviours.
         *
         * @param name the constructor's name
         * @param length the constructor's length property
         * @param call should usually be a static method reference that can be cast as a {@link
         *     JSCodeExec<JSFunction>}. This is what will be executed if the constructor is used as
         *     a normal function.
         * @param construct should usually be a static method reference that can be cast as a {@link
         *     JSCodeExec<JSFunction>} This is what will be executed if the constructor is used as a
         *     constructor.
         * @param protoAttrs the attributes for the constructor's prototype property
         */
        public Builder(
                String name,
                int length,
                BuiltInJSCodeExec<JSFunction> call,
                BuiltInJSCodeExec<JSFunction> construct,
                int protoAttrs) {
            this.ctor =
                    buildDescriptor(name, length, buildOptJSCode(call), buildOptJSCode(construct));
            this.protoAttrs = protoAttrs;
        }

        public Builder(
                SymbolKey name,
                int length,
                BuiltInJSCodeExec<JSFunction> call,
                BuiltInJSCodeExec<JSFunction> construct,
                int protoAttrs) {
            this.ctor =
                    buildDescriptor(name, length, buildOptJSCode(call), buildOptJSCode(construct));
            this.protoAttrs = protoAttrs;
        }

        public Builder(
                SymbolKey name,
                String ctorName,
                int length,
                BuiltInJSCodeExec<JSFunction> call,
                BuiltInJSCodeExec<JSFunction> construct,
                int protoAttrs) {
            this.ctor =
                    buildDescriptor(
                            ctorName, length, buildOptJSCode(call), buildOptJSCode(construct));
            this.protoAttrs = protoAttrs;
        }

        /**
         * Adds a method on the constructor with the standard property attributes for a method on a
         * built in constructor.
         *
         * @param name the method's name. The symbol will be used as the method's key in the owning
         *     scope, and text of that symbol will be used as the method's name.
         * @param length the method's length property
         * @param code should usually be a static method reference that can be cast as a {@link
         *     JSCodeExec<JSFunction>}. This is what will be executed when the method is called.
         * @return this {@link Builder}
         */
        public Builder<P> withMethod(
                Destination dest, SymbolKey name, int length, BuiltInJSCodeExec<JSFunction> code) {
            return withMethod(dest, name, length, code, DONTENUM, DONTENUM | READONLY);
        }

        /**
         * Adds a method on the constructor with the custom property attributes.
         *
         * @param name the method's name. The symbol will be used as the method's key in the owning
         *     scope, and text of that symbol will be used as the method's name.
         * @param length the method's length property
         * @param code should usually be a static method reference that can be cast as a {@link
         *     JSCodeExec<JSFunction>}. This is what will be executed when the method is called.
         * @param attributes the attributes for the method's property on the constructor
         * @param stdAttrs the attributes for the method's standard properties
         * @return this {@link Builder}
         */
        public Builder<P> withMethod(
                Destination dest,
                SymbolKey name,
                int length,
                BuiltInJSCodeExec<JSFunction> code,
                int attributes,
                int stdAttrs) {
            return withMethodInt(
                    dest, name, "[" + name.getName() + "]", length, code, attributes, stdAttrs);
        }

        /**
         * Adds a method on the constructor with the standard property attributes for a method on a
         * built in constructor.
         *
         * @param name the method's name.
         * @param length the method's length property
         * @param code should usually be a static method reference that can be cast as a {@link
         *     JSCodeExec<JSFunction>}. This is what will be executed when the method is called.
         * @return this {@link Builder}
         */
        public Builder<P> withMethod(
                Destination dest, String name, int length, BuiltInJSCodeExec<JSFunction> code) {
            return withMethod(dest, name, length, code, DONTENUM, DONTENUM | READONLY);
        }

        /**
         * Adds a method on the constructor with the custom property attributes.
         *
         * @param name the method's name.
         * @param length the method's length property
         * @param code should usually be a static method reference that can be cast as a {@link
         *     JSCodeExec<JSFunction>}. This is what will be executed when the method is called.
         * @param attributes the attributes for the method's property on the constructor
         * @param stdAttrs the attributes for the method's standard properties
         * @return this {@link Builder}
         */
        public Builder<P> withMethod(
                Destination dest,
                String name,
                int length,
                BuiltInJSCodeExec<JSFunction> code,
                int attributes,
                int stdAttrs) {
            return withMethodInt(dest, name, name, length, code, attributes, stdAttrs);
        }

        private Builder<P> withMethodInt(
                Destination dest,
                Object name,
                String descName,
                int length,
                BuiltInJSCodeExec<JSFunction> code,
                int attributes,
                int stdAttrs) {
            var props =
                    switch (dest) {
                        case CTOR -> this.ctorProps;
                        case PROTO -> this.protoProps;
                    };
            props.addFunction(
                    new FuncPropDesc<>(
                            name,
                            buildDescriptor(name, length, buildOptJSCode(code)),
                            attributes,
                            stdAttrs));
            return this;
        }

        /**
         * Adds an accessor based property to the constructor or prototype with custom property
         * attributes.
         *
         * @param dest destination for this property
         * @param name the property's name.
         * @param getter should usually be a static method reference that can be cast as a {@link
         *     LambdaSetterFunction}. This is what will be executed when the property is set..
         * @param attributes the attributes for the property on the prototype
         * @return this {@link Builder}
         */
        public Builder<P> withProp(
                Destination dest,
                String name,
                LambdaGetterFunction getter,
                LambdaSetterFunction setter,
                int attributes) {
            var props =
                    switch (dest) {
                        case CTOR -> this.ctorProps;
                        case PROTO -> this.protoProps;
                    };
            props.addProp(new LambdaGetSetPropDesc<>(name, getter, setter, attributes));
            return this;
        }

        /**
         * Version of {@link #withProp(Destination, String, LambdaGetterFunction,
         * LambdaSetterFunction, int)} that takes a {@link SymbolKey} as the name.
         */
        public Builder<P> withProp(
                Destination dest,
                SymbolKey name,
                LambdaGetterFunction getter,
                LambdaSetterFunction setter,
                int attributes) {
            var props =
                    switch (dest) {
                        case CTOR -> this.ctorProps;
                        case PROTO -> this.protoProps;
                    };
            props.addProp(new LambdaGetSetPropDesc<>(name, getter, setter, attributes));
            return this;
        }

        public Builder<P> withProp(
                Destination dest,
                String name,
                BuiltInDescriptor.Getter<?> getter,
                BuiltInDescriptor.Setter<?> setter,
                int attributes) {
            var props =
                    switch (dest) {
                        case CTOR -> this.ctorProps;
                        case PROTO -> this.protoProps;
                    };
            props.addProp(new BuiltInPropDesc(name, getter, setter, attributes));
            return this;
        }

        public Builder<P> withProp(
                Destination dest,
                SymbolKey name,
                BuiltInDescriptor.Getter<?> getter,
                BuiltInDescriptor.Setter<?> setter,
                int attributes) {
            var props =
                    switch (dest) {
                        case CTOR -> this.ctorProps;
                        case PROTO -> this.protoProps;
                    };
            props.addProp(new BuiltInPropDesc(name, getter, setter, attributes));
            return this;
        }

        /**
         * Version of {@link #withProp(Destination, String, LambdaGetterFunction,
         * LambdaSetterFunction, int)} that takes a {@link ValueCreator} rather than a getter and
         * setter.
         */
        public Builder<P> withProp(Destination dest, String name, ValueCreator creator) {
            dest.get(this).addProp(new CreateValuePropDesc<>(name, creator));
            return this;
        }

        /**
         * Version of {@link #withProp(Destination, SymbolKey, LambdaGetterFunction,
         * LambdaSetterFunction, int)} that takes a {@link ValueCreator} rather than a getter and
         * setter.
         */
        public Builder<P> withProp(Destination dest, SymbolKey name, ValueCreator creator) {
            dest.get(this).addProp(new CreateValuePropDesc<>(name, creator));
            return this;
        }

        /**
         * Convenience method to create an alias of the orignally named slot with the specified
         * attributes.
         */
        public static ValueCreator alias(String original, int attributes) {
            return new Alias(original, attributes);
        }

        /** Convenience method to create an alias of the orignally named slot. */
        public static ValueCreator aliss(String original) {
            return alias(original, DONTENUM | READONLY | PERMANENT);
        }

        /**
         * Convenience method to create a slot with the specified value and attributes. This should
         * only be used for simply values such as strings, symbols, and numbers which remain truly
         * constant between contexts.
         */
        public static ValueCreator value(Object value, int attributes) {
            return new ConstantValue(value, attributes);
        }

        /**
         * Convenience method to create a slot with the specified value. This should only be used
         * for simply values such as strings, symbols, and numbers which remain truly constant
         * between contexts.
         */
        public static ValueCreator value(Object value) {
            return value(value, DONTENUM | READONLY | PERMANENT);
        }

        @SuppressWarnings("unchecked")
        private JSCode<JSFunction> buildOptJSCode(BuiltInJSCodeExec<JSFunction> code) {
            return new BuiltInJSCode(code, (JSCodeResume<JSFunction>) JSCodeResume.NULL_RESUMABLE);
        }

        private JSDescriptor<JSFunction> buildDescriptor(
                Object id, int length, JSCode<JSFunction> code) {
            return buildDescriptor(id, length, code, null);
        }

        private JSDescriptor<JSFunction> buildDescriptor(
                Object id, int length, JSCode<JSFunction> call, JSCode<JSFunction> construct) {
            String name =
                    id instanceof String ? (String) id : ("[" + ((SymbolKey) id).getName() + "]");
            var builder = new JSDescriptor.Builder<JSFunction>();
            builder.code = identityBuilder(call);
            builder.constructor = identityBuilder(construct);
            builder.name = name;
            builder.arity = length;
            // Built in functions do not default `thisObj` or perform
            // `toObject` on it unless specified, so we'll mark them as strict.
            builder.isStrict = true;
            builder.paramCount = length;
            var paramNames = new String[length];
            Arrays.fill(paramNames, "");
            builder.paramAndVarNames = paramNames;
            builder.paramIsConst = new boolean[length];
            builder.paramIsLet = new boolean[length];
            builder.paramAndVarCount = length;
            builder.sourceCodeProvider = BuiltInSourceCodeProvider.INSTANCE;
            builder.sourceStart = 0;
            builder.sourceEnd = 0;

            builder.hasPrototype = true;
            return builder.build(desc -> {});
        }

        /**
         * Members added after this call only exist when the language version is at least {@code
         * version}. Use {@code 0} to go back to adding members that always exist. Gated members are
         * only meaningful for a {@link ClassSpec}, and a descriptor from {@link #build()} contains
         * all of them.
         */
        public Builder<P> fromVersion(int version) {
            ctorProps.minVersion = version;
            protoProps.minVersion = version;
            return this;
        }

        public ClassDescriptor<P> build() {
            return ClassDescriptor.create(ctor, protoAttrs, ctorProps, protoProps);
        }

        /**
         * Builds a {@link ClassSpec}, which keeps every member added so far along with the version
         * from which it applies, to be resolved into a {@link ClassDescriptor} for each
         * configuration.
         */
        public ClassSpec<P> buildSpec() {
            return new ClassSpec<>(
                    ctor,
                    protoAttrs,
                    ctorProps.forVersion(Integer.MAX_VALUE),
                    protoProps.forVersion(Integer.MAX_VALUE));
        }
    }

    static <P extends ScriptableObject> ClassDescriptor<P> create(
            JSDescriptor<JSFunction> ctor,
            int protoAttrs,
            Props<JSFunction> ctorProps,
            Props<P> protoProps) {
        var ctorMap = new CompactDescriptorMap.Builder<Scriptable, JSFunction>();
        var ctorIter = ctorProps.map.build().iterator();
        while (ctorIter.hasNext()) {
            ctorMap.withDescriptor(ctorIter.next());
        }
        var protoMap = new CompactDescriptorMap.Builder<Scriptable, P>();
        var protoIter = protoProps.map.build().iterator();
        while (protoIter.hasNext()) {
            protoMap.withDescriptor(protoIter.next());
        }

        return new ClassDescriptor<P>(
                ctor,
                protoAttrs,
                List.copyOf(ctorProps.funcs),
                List.copyOf(ctorProps.props),
                List.copyOf(protoProps.funcs),
                List.copyOf(protoProps.props),
                ctorMap.build(),
                protoMap.build());
    }

    static boolean isBuiltIn(JSCode<?> code) {
        return code instanceof BuiltInJSCode;
    }

    private static class BuiltInJSCode extends JSCode<JSFunction> implements Serializable {

        private static final long serialVersionUID = -346984669839537590L;

        private final JSCodeExec<JSFunction> exec;
        private final JSCodeResume<JSFunction> resume;

        private BuiltInJSCode(JSCodeExec<JSFunction> exec, JSCodeResume<JSFunction> resume) {
            this.exec = exec;
            this.resume = resume;
        }

        @Override
        public Object execute(
                Context cx,
                JSFunction executableObject,
                Object newTarget,
                VarScope scope,
                Object thisObj,
                Object[] args) {
            return exec.execute(cx, executableObject, newTarget, scope, thisObj, args);
        }

        @Override
        public Object resume(
                Context cx,
                JSFunction executableObject,
                Object state,
                VarScope scope,
                int operation,
                Object value) {
            return resume.resume(cx, executableObject, state, scope, operation, value);
        }

        @Serial
        private void readObject(ObjectInputStream stream)
                throws IOException, ClassNotFoundException {
            Context.checkDeserializationEnabled();
            stream.defaultReadObject();
        }

        @Serial
        private void writeObject(ObjectOutputStream stream) throws IOException {
            Context.checkSerializationEnabled();
            stream.defaultWriteObject();
        }

        @Serial
        private void readObjectNoData() throws InvalidObjectException {
            throw new InvalidObjectException("Missing serialized Rhino object data");
        }
    }

    public static BuiltInJSCodeExec<JSFunction> typeError() {
        return (c, f, nt, s, thisObj, args) -> {
            throw ScriptRuntime.typeErrorById("msg.only.from.new", f.getFunctionName());
        };
    }

    public interface BuiltInJSCodeExec<U extends ScriptOrFn<U>>
            extends JSCodeExec<U>, Serializable {}

    public interface BuiltInJSCodeResume<U extends ScriptOrFn<U>>
            extends JSCodeExec<U>, Serializable {}

    private static JSCode.Builder<JSFunction> identityBuilder(JSCode<JSFunction> code) {
        return new JSCode.Builder<JSFunction>() {
            @Override
            public JSCode<JSFunction> build() {
                return code;
            }
        };
    }
}
