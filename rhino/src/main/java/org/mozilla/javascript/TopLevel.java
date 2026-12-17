/* -*- Mode: java; tab-width: 8; indent-tabs-mode: nil; c-basic-offset: 4 -*-
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.javascript;

import static org.mozilla.javascript.UniqueTag.NOT_FOUND;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.io.Serializable;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Set;

/**
 * A top-level scope object that provides special means to cache and preserve the initial values of
 * the built-in constructor properties for better ECMAScript compliance.
 *
 * <p>ECMA 262 requires that most constructors used internally construct objects with the original
 * prototype object as value of their [[Prototype]] internal property. Since built-in global
 * constructors are defined as writable and deletable, this means they should be cached to protect
 * against redefinition at runtime.
 *
 * <p>In order to implement this efficiently, this class provides a mechanism to access the original
 * built-in global constructors and their prototypes via numeric class-ids. To make use of this, the
 * new {@link ScriptRuntime#newBuiltinObject ScriptRuntime.newBuiltinObject} and {@link
 * ScriptRuntime#setBuiltinProtoAndParent ScriptRuntime.setBuiltinProtoAndParent} methods should be
 * used to create and initialize objects of built-in classes instead of their generic counterparts.
 *
 * <p>Calling {@link org.mozilla.javascript.Context#initStandardObjects()} with an instance of this
 * class as argument will automatically cache built-in classes after initialization. For other
 * setups involving top-level scopes that inherit global properties from their prototypes (e.g. with
 * dynamic scopes) embeddings should explicitly call {@link #cacheBuiltins(boolean)} to initialize
 * the class cache for each top-level scope.
 */
public class TopLevel extends ScopeObject {

    @Serial private static final long serialVersionUID = -4648046356662472260L;

    /** An enumeration of built-in ECMAScript objects. */
    public enum Builtins {
        /** The built-in Object type. */
        Object,
        /** The built-in Array type. */
        Array,
        /** The built-in Function type. */
        Function,
        /** The built-in String type. */
        String,
        /** The built-in Number type. */
        Number,
        /** The built-in Boolean type. */
        Boolean,
        /** The built-in RegExp type. */
        RegExp,
        /** The built-in Error type. */
        Error,
        /** The built-in Symbol type. */
        Symbol,
        /** The built-in GeneratorFunction type. */
        GeneratorFunction,
        /** The built-in BigInt type. */
        BigInt,
        /** The built-in Promise type. */
        Promise,
        Date,
        Map,
        Set,
        WeakMap,
        WeakSet,
        Proxy,
        ArrayBuffer,
        SharedArrayBuffer,
        Int8Array,
        Uint8Array,
        Uint8ClampedArray,
        Int16Array,
        Uint16Array,
        Int32Array,
        Uint32Array,
        BigInt64Array,
        BigUint64Array,
        Float16Array,
        Float32Array,
        Float64Array,
        /** The %TypedArray% intrinsic, which is not bound to a global property. */
        TypedArray,
        DataView,
        Iterator,
        Script,
        Continuation,
        CallSite,
        WeakRef,
        FinalizationRegistry,
        XML,
        XMLList,
        Namespace,
        QName,
        JavaAdapter
    }

    /** An enumeration of built-in objects which are not constructors. */
    public enum Intrinsics {
        /** %GeneratorPrototype% */
        GeneratorPrototype,
        /** The prototype of legacy generators. */
        LegacyGeneratorPrototype,
        /** %IteratorPrototype% */
        IteratorPrototype,
        /** %IteratorHelperPrototype% */
        IteratorHelperPrototype,
        /** %WrapForValidIteratorPrototype% */
        WrapForValidIteratorPrototype,
        /** %ArrayIteratorPrototype% */
        ArrayIteratorPrototype,
        /** %StringIteratorPrototype% */
        StringIteratorPrototype,
        /** %RegExpStringIteratorPrototype% */
        RegExpStringIteratorPrototype,
        /** %MapIteratorPrototype% */
        MapIteratorPrototype,
        /** %SetIteratorPrototype% */
        SetIteratorPrototype,
        /** The prototype of iterators over Java iterables. */
        JavaIterableIteratorPrototype,
        /** The prototype of iterators over Java maps. */
        JavaMapIteratorPrototype,
        /** The legacy StopIteration object. */
        StopIteration
    }

    /** An enumeration of built-in native errors. [ECMAScript 5 - 15.11.6] */
    enum NativeErrors {
        /** The AggregateError */
        AggregateError,
        /** Basic Error */
        Error,
        /** The native EvalError. */
        EvalError,
        /** The native RangeError. */
        RangeError,
        /** The native ReferenceError. */
        ReferenceError,
        /** The native SyntaxError. */
        SyntaxError,
        /** The native TypeError. */
        TypeError,
        /** The native URIError. */
        URIError,
        /** The native InternalError (non-standard). */
        InternalError,
        /** The native JavaException (non-standard). */
        JavaException
    }

    public static class GlobalThis extends ScriptableObject {

        @Override
        public String getClassName() {
            return "global";
        }
    }

    /**
     * A built-in constructor which may not have been initialized yet. Entries are never replaced
     * once added to the cache; resolving one only updates its value.
     */
    static final class BuiltinEntry implements Serializable {
        @Serial private static final long serialVersionUID = 3101457201418519047L;

        private Object value;
        private final LazilyLoadedCtor<?> lazy;
        private final Initializable initializer;
        private final VarScope scope;
        private final boolean sealed;
        private final ContextTemplate template;

        private BuiltinEntry(
                Object value,
                LazilyLoadedCtor<?> lazy,
                Initializable initializer,
                VarScope scope,
                boolean sealed,
                ContextTemplate template) {
            this.value = value;
            this.lazy = lazy;
            this.initializer = initializer;
            this.scope = scope;
            this.sealed = sealed;
            this.template = template;
        }

        @Serial
        private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
            Context.checkDeserializationEnabled();
            in.defaultReadObject();
        }

        @Serial
        private void writeObject(ObjectOutputStream out) throws IOException {
            Context.checkSerializationEnabled();
            out.defaultWriteObject();
        }

        @Serial
        private void readObjectNoData() throws InvalidObjectException {
            throw new InvalidObjectException("Missing serialized Rhino object data");
        }

        static BuiltinEntry resolved(Object value) {
            return new BuiltinEntry(value, null, null, null, false, null);
        }

        static BuiltinEntry lazy(LazilyLoadedCtor<?> lazy) {
            return new BuiltinEntry(null, lazy, null, null, false, null);
        }

        /** An entry which is not bound to any property in the scope. */
        static BuiltinEntry unbound(
                VarScope scope,
                boolean sealed,
                ContextTemplate template,
                Initializable initializer) {
            return new BuiltinEntry(null, null, initializer, scope, sealed, template);
        }

        BaseFunction get() {
            Object v = getValue();
            return v instanceof BaseFunction ? (BaseFunction) v : null;
        }

        Object getValue() {
            Object v = value;
            return v != null ? v : resolve();
        }

        boolean isResolved() {
            return value != null;
        }

        private Object resolve() {
            if (lazy != null) {
                lazy.init();
                Object v = lazy.getValue();
                value = v;
                return v;
            }
            synchronized (this) {
                if (value == null) {
                    value =
                            InitContext.forLazy(initializer, template, sealed)
                                    .run(initializer, scope);
                }
                return value;
            }
        }
    }

    private EnumMap<Builtins, BuiltinEntry> ctors;
    private EnumMap<NativeErrors, BuiltinEntry> errors;
    private EnumMap<Intrinsics, BuiltinEntry> intrinsics = new EnumMap<>(Intrinsics.class);
    private transient ScriptableObject globalThis;
    private transient Set<String> detachedDefinitions;
    // Set while the standard objects are defined, so that the global's definitions are staged.
    private transient ContextTemplate stagingTemplate;

    @Serial
    private void writeObject(ObjectOutputStream out) throws IOException {
        Context.checkSerializationEnabled();
        out.defaultWriteObject();
        out.writeObject(globalThis);
    }

    @Serial
    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        Context.checkDeserializationEnabled();
        in.defaultReadObject();
        globalThis = (ScriptableObject) in.readObject();
    }

    public TopLevel() {
        this(new GlobalThis());
    }

    public TopLevel(ScriptableObject customGlobal) {
        super(null);
        globalThis = customGlobal;
    }

    public static TopLevel createIsolate(TopLevel parent) {
        var newGlobal = new NativeObject();
        newGlobal.setPrototype(parent.getGlobalThis());
        newGlobal.setParentScope(null);
        newGlobal.put("globalThis", newGlobal, newGlobal);
        newGlobal.setAttributes("globalThis", ScriptableObject.DONTENUM);
        newGlobal.put("global", newGlobal, newGlobal);
        newGlobal.setAttributes("global", ScriptableObject.DONTENUM);
        var isolate = new TopLevel(newGlobal);
        isolate.copyAssociatedValue(parent);
        isolate.copyBuiltins(parent, false);
        return isolate;
    }

    public static TopLevel createIsolate(TopLevel parent, ScriptableObject customGlobal) {
        customGlobal.setParentScope(null);
        customGlobal.setPrototype(parent.getGlobalThis());
        var isolate = new TopLevel(customGlobal);
        isolate.copyAssociatedValue(parent);
        isolate.copyBuiltins(parent, false);
        return isolate;
    }

    /**
     * Only use this function if you have already set the customGlobal's prototype chain to point to
     * this top level's global object. This should only be done if you know for certain that no
     * other use will be made of this prototype chain.
     */
    public static TopLevel createIsolateCustomPrototypeChain(
            TopLevel parent, ScriptableObject customGlobal) {
        customGlobal.setParentScope(null);
        var isolate = new TopLevel(customGlobal);
        isolate.copyAssociatedValue(parent);
        isolate.copyBuiltins(parent, false);
        return isolate;
    }

    /**
     * Cache the built-in ECMAScript objects to protect them against modifications by the script.
     * This method is called automatically by {@link ScriptRuntime#initStandardObjects
     * ScriptRuntime.initStandardObjects} if the scope argument is an instance of this class. It
     * only has to be called by the embedding if a top-level scope is not initialized through {@code
     * initStandardObjects()}.
     *
     * <p>This method is deprecated and kept for compatibility. Please use either {@link
     * cacheBuiltins(boolean)} or {@link copyBuiltins(TopLevel, boolean)} instead.
     */
    @Deprecated
    public void cacheBuiltins(TopLevel scope, boolean sealed) {
        cacheBuiltins(sealed);
    }

    public void cacheBuiltins(boolean sealed) {
        clearCache();
        cacheRemainingBuiltins(sealed);
    }

    /**
     * Define a lazily initialized built-in constructor. The global property and the cache share the
     * same initializer, so the constructor is only built once, when either is first used.
     */
    public void defineLazyBuiltin(Builtins type, boolean sealed, Initializable init) {
        var lazy = new LazilyLoadedCtor<>(this, type.name(), sealed, true, init);
        ctors.put(type, BuiltinEntry.lazy(lazy));
    }

    /** As above, but the initializer will see the configuration of {@code ic}. */
    public void defineLazyBuiltin(InitContext ic, Builtins type, ConfigAwareInitializable init) {
        var lazy = new LazilyLoadedCtor<>(ic, this, type.name(), true, init);
        ctors.put(type, BuiltinEntry.lazy(lazy));
    }

    /** Define a built-in constructor which is not bound to any property in the scope. */
    public void defineUnboundBuiltin(Builtins type, boolean sealed, Initializable init) {
        ctors.put(type, BuiltinEntry.unbound(this, sealed, null, init));
    }

    /** As above, but the initializer will see the configuration of {@code ic}. */
    public void defineUnboundBuiltin(InitContext ic, Builtins type, ConfigAwareInitializable init) {
        ctors.put(type, BuiltinEntry.unbound(this, ic.isSealed(), ic.getTemplate(), init));
    }

    /** Register an already built constructor in the builtin cache. */
    void defineBuiltin(Builtins type, BaseFunction ctor) {
        ctors.put(type, BuiltinEntry.resolved(ctor));
    }

    /** Define a lazily initialized native error constructor. */
    void defineLazyError(InitContext ic, NativeErrors type, ConfigAwareInitializable init) {
        var lazy = new LazilyLoadedCtor<>(ic, this, type.name(), true, init);
        errors.put(type, BuiltinEntry.lazy(lazy));
    }

    /**
     * Define a lazily initialized intrinsic which is also bound to a global property of the same
     * name. The global property and the cache share the same initializer, so the value is only
     * built once, when either is first used.
     */
    void defineLazyIntrinsic(InitContext ic, Intrinsics type, ConfigAwareInitializable init) {
        var lazy = new LazilyLoadedCtor<>(ic, this, type.name(), true, init);
        intrinsics.put(type, BuiltinEntry.lazy(lazy));
    }

    /** Define an intrinsic which is not bound to any property in the scope. */
    public void defineUnboundIntrinsic(Intrinsics type, boolean sealed, Initializable init) {
        intrinsics.put(type, BuiltinEntry.unbound(this, sealed, null, init));
    }

    /** As above, but the initializer will see the configuration of {@code ic}. */
    public void defineUnboundIntrinsic(
            InitContext ic, Intrinsics type, ConfigAwareInitializable init) {
        intrinsics.put(type, BuiltinEntry.unbound(this, ic.isSealed(), ic.getTemplate(), init));
    }

    /**
     * Get the intrinsic with the given {@code type} from the top-level scope of {@code scope},
     * building it if it has not been used yet. Returns null if it has not been defined.
     */
    public static Object getIntrinsic(VarScope scope, Intrinsics type) {
        BuiltinEntry entry = ScriptableObject.getTopLevelScope(scope).intrinsics.get(type);
        return entry != null ? entry.getValue() : null;
    }

    /** Add cache entries for any built-ins which were not defined with defineLazyBuiltin. */
    void cacheRemainingBuiltins(boolean sealed) {
        cacheRemainingBuiltins(null, sealed);
    }

    void cacheRemainingBuiltins(ContextTemplate template, boolean sealed) {
        for (Builtins builtin : Builtins.values()) {
            if (ctors.containsKey(builtin)) {
                continue;
            }
            Object value = findBuiltin(builtin.name());
            if (value instanceof LazilyLoadedCtor) {
                ctors.put(builtin, BuiltinEntry.lazy((LazilyLoadedCtor<?>) value));
            } else if (value instanceof BaseFunction) {
                ctors.put(builtin, BuiltinEntry.resolved(value));
            } else if (builtin == Builtins.GeneratorFunction) {
                // Handle weird situation of "GeneratorFunction" being a real constructor
                // which is never registered in the top-level scope
                ctors.put(
                        builtin,
                        BuiltinEntry.unbound(
                                this,
                                sealed,
                                template,
                                (ConfigAwareInitializable) BaseFunction::initAsGeneratorFunction));
            } else if (builtin == Builtins.TypedArray && ctors.containsKey(Builtins.Int8Array)) {
                // %TypedArray% is never registered in the top-level scope, so find it from one
                // of its subclasses to make sure we share the same one
                ctors.put(
                        builtin,
                        BuiltinEntry.unbound(
                                this,
                                sealed,
                                template,
                                (lcx, lscope, lsealed) ->
                                        getBuiltinCtor(Builtins.Int8Array).getPrototype()));
            }
        }
        for (NativeErrors error : NativeErrors.values()) {
            if (errors.containsKey(error)) {
                continue;
            }
            Object value = findBuiltin(error.name());
            if (value instanceof LazilyLoadedCtor) {
                errors.put(error, BuiltinEntry.lazy((LazilyLoadedCtor<?>) value));
            } else if (value instanceof BaseFunction) {
                errors.put(error, BuiltinEntry.resolved(value));
            }
        }
    }

    /**
     * Look up a built-in by name without initializing it, returning its initializer if the property
     * found is still lazily loaded.
     */
    private Object findBuiltin(String name) {
        Slot<?, ?, ?> slot = getMap().query(name, 0);
        if (slot == null && globalThis.getMap() instanceof GlobalStaging) {
            var staging = (GlobalStaging) globalThis.getMap();
            var staged = staging.stagedDescriptor(name);
            if (staged != null) {
                return staging.stagedValue(name);
            }
        }
        Scriptable obj = globalThis;
        while (slot == null && obj instanceof ScriptableObject && !(obj instanceof NativeProxy)) {
            slot = ((ScriptableObject) obj).getMap().query(name, 0);
            obj = obj.getPrototype();
        }
        if (slot != null
                && slot.getDescriptor() instanceof LazySlotDescriptor
                && slot.getRawValue() instanceof LazilyLoadedCtor) {
            return slot.getRawValue();
        }
        return ScriptableObject.getProperty(this, name);
    }

    public void copyBuiltins(TopLevel other, boolean sealed) {
        ctors = other.ctors;
        errors = other.errors;
        intrinsics = other.intrinsics;
    }

    /** Resets the cache; this is necessary, when standard objects are reinitialized. */
    void clearCache() {
        ctors = new EnumMap<>(Builtins.class);
        errors = new EnumMap<>(NativeErrors.class);
    }

    /**
     * Static helper method to get a built-in object constructor with the given {@code type} from
     * the given {@code scope}. If the scope is not an instance of this class or does have a cache
     * of built-ins, the constructor is looked up via normal property lookup.
     *
     * @param cx the current Context
     * @param scope the top-level scope
     * @param type the built-in type
     * @return the built-in constructor
     */
    public static Function getBuiltinCtor(Context cx, VarScope scope, Builtins type) {
        // must be called with top level scope
        assert scope.getParentScope() == null;
        if (scope instanceof TopLevel) {
            Function result = ((TopLevel) scope).getBuiltinCtor(type);
            if (result != null) {
                return result;
            }
        }
        // fall back to normal constructor lookup
        Object typeName;
        if (type == Builtins.GeneratorFunction) {
            // GeneratorFunction isn't stored in scope with that name, but in case
            // we end up falling back to this value then we have to
            // look this up using a hidden name.
            typeName = BaseFunction.GENERATOR_FUNCTION_CLASS;
        } else {
            typeName = type.name();
        }
        if (typeName instanceof String) {
            return ScriptRuntime.getExistingCtor(cx, scope, (String) typeName);
        } else {
            return ScriptRuntime.getExistingCtor(cx, scope, (SymbolKey) typeName);
        }
    }

    /**
     * Static helper method to get a native error constructor with the given {@code type} from the
     * given {@code scope}. If the scope is not an instance of this class or does have a cache of
     * native errors, the constructor is looked up via normal property lookup.
     *
     * @param cx the current Context
     * @param scope the top-level scope
     * @param type the native error type
     * @return the native error constructor
     */
    static Function getNativeErrorCtor(Context cx, VarScope scope, NativeErrors type) {
        // must be called with top level scope
        assert scope.getParentScope() == null;
        if (scope instanceof TopLevel) {
            Function result = ((TopLevel) scope).getNativeErrorCtor(type);
            if (result != null) {
                return result;
            }
        }
        // fall back to normal constructor lookup
        return ScriptRuntime.getExistingCtor(cx, scope, type.name());
    }

    /**
     * Static helper method to get a built-in object prototype with the given {@code type} from the
     * given {@code scope}. If the scope is not an instance of this class or does have a cache of
     * built-ins, the prototype is looked up via normal property lookup.
     *
     * @param scope the top-level scope
     * @param type the built-in type
     * @return the built-in prototype
     */
    @SuppressWarnings("AmbiguousMethodReference")
    public static Scriptable getBuiltinPrototype(TopLevel scope, Builtins type) {
        // must be called with top level scope
        Scriptable result = ((TopLevel) scope).getBuiltinPrototype(type);
        if (result != null) {
            return result;
        }

        Object typeName;
        if (type == Builtins.GeneratorFunction) {
            // GeneratorFunction isn't stored in scope with that name, but in case
            // we end up falling back to this value then we have to
            // look this up using a hidden name.
            typeName = BaseFunction.GENERATOR_FUNCTION_CLASS;
        } else {
            typeName = type.name();
        }
        if (typeName instanceof String) {
            return ScriptableObject.getClassPrototype(scope, (String) typeName);
        } else {
            return ScriptableObject.getClassPrototype(scope, (SymbolKey) typeName);
        }
    }

    /**
     * Static helper method to get a built-in object prototype with the given {@code type} from the
     * given {@code scope}. If the scope is not an instance of this class or does not have a cache
     * of built-ins, the prototype is looked up via normal property lookup.
     *
     * @param scope the top-level scope
     * @param type the built-in type
     * @return the built-in prototype
     */
    @SuppressWarnings("AmbiguousMethodReference")
    static Scriptable getBuiltinPrototype(TopLevel scope, NativeErrors type) {
        // must be called with top level scope
        Scriptable result = ((TopLevel) scope).getBuiltinPrototype(type);
        if (result != null) {
            return result;
        }

        Object typeName;
        typeName = type.name();
        if (typeName instanceof String) {
            return ScriptableObject.getClassPrototype(scope, (String) typeName);
        } else {
            return ScriptableObject.getClassPrototype(scope, (SymbolKey) typeName);
        }
    }

    /**
     * Get the cached built-in object constructor from this scope with the given {@code type}.
     * Returns null if {@link #cacheBuiltins(boolean)} has not been called on this object.
     *
     * @param type the built-in type
     * @return the built-in constructor
     */
    public BaseFunction getBuiltinCtor(Builtins type) {
        if (ctors == null) {
            return null;
        }
        BuiltinEntry entry = ctors.get(type);
        return entry != null ? entry.get() : null;
    }

    /**
     * Get the cached native error constructor from this scope with the given {@code type}. Returns
     * null if {@link #cacheBuiltins(boolean)} has not been called on this object.
     *
     * @param type the native error type
     * @return the native error constructor
     */
    BaseFunction getNativeErrorCtor(NativeErrors type) {
        if (errors == null) {
            return null;
        }
        BuiltinEntry entry = errors.get(type);
        return entry != null ? entry.get() : null;
    }

    /**
     * Get the cached built-in object prototype from this scope with the given {@code type}. Returns
     * null if {@link #cacheBuiltins(boolean)} has not been called on this object.
     *
     * @param type the built-in type
     * @return the built-in prototype
     */
    @SuppressWarnings("AmbiguousMethodReference")
    public Scriptable getBuiltinPrototype(Builtins type) {
        BaseFunction func = getBuiltinCtor(type);
        Object proto = func != null ? func.getPrototypeProperty() : null;
        return proto instanceof Scriptable ? (Scriptable) proto : null;
    }

    /**
     * Get the cached built-in object prototype from this scope with the given {@code type}. Returns
     * null if {@link #cacheBuiltins(boolean)} has not been called on this object.
     *
     * @param type the built-in type
     * @return the built-in prototype
     */
    @SuppressWarnings("AmbiguousMethodReference")
    public Scriptable getBuiltinPrototype(NativeErrors type) {
        BaseFunction func = getNativeErrorCtor(type);
        Object proto = func != null ? func.getPrototypeProperty() : null;
        return proto instanceof Scriptable ? (Scriptable) proto : null;
    }

    public ScriptableObject getGlobalThis() {
        return globalThis;
    }

    @Override
    public Object get(String name, VarScope start) {
        var res = super.get(name, start);
        if (res != NOT_FOUND) {
            return res;
        }
        return ScriptableObject.getProperty(globalThis, name);
    }

    @Override
    public boolean put(String name, VarScope start, Object value) {
        if (super.has(name, start)) {
            return super.put(name, start, value);
        } else {
            return ScriptableObject.putProperty(globalThis, name, value);
        }
    }

    @Override
    public boolean has(String name, VarScope start) {
        return super.has(name, start) || ScriptableObject.hasProperty(globalThis, name);
    }

    @Override
    public boolean delete(String name) {
        return globalThis.delete(name);
    }

    @Override
    public void sealObject() {
        globalThis.sealObject();
        super.sealObject();
    }

    @Override
    public void defineProperty(String propertyName, Object value, int attributes) {
        if (detachedDefinitions != null && detachedDefinitions.contains(propertyName)) {
            return;
        }
        var staging = staging();
        if (staging != null
                && staging.stage(
                        new SimpleDescriptor<>(propertyName, 0, (short) attributes), value)) {
            return;
        }
        globalThis.defineProperty(propertyName, value, attributes);
    }

    /** As {@code put(name, this, value)}, staged if the global's definitions are. */
    void putGlobal(String name, Object value) {
        var staging = staging();
        if (staging != null && staging.stage(new SimpleDescriptor<>(name, 0, (short) 0), value)) {
            return;
        }
        put(name, this, value);
    }

    /**
     * Stages the definitions made on the global object until {@link #endStaging()}, if it is a
     * plain {@link GlobalThis}, so they can be installed together.
     */
    void startStaging(ContextTemplate template) {
        if (globalThis.getClass() == GlobalThis.class) {
            stagingTemplate = template;
        }
    }

    void endStaging() {
        var staging = globalThis.getMap();
        stagingTemplate = null;
        if (staging instanceof GlobalStaging) {
            ((GlobalStaging) staging).flush();
        }
    }

    /** The staging map of the global object, or null if definitions are not being staged. */
    GlobalStaging staging() {
        return stagingTemplate == null ? null : GlobalStaging.start(globalThis, stagingTemplate);
    }

    /**
     * Called before the initializer of a lazily loaded global runs. If the global no longer holds
     * that initializer, because it was replaced or deleted, the initializer must not define it
     * again, so its definitions of the property are ignored until {@link
     * #reattachDefinition(String)} is called. Returns whether the definition was detached.
     */
    synchronized boolean detachDefinition(String name, LazilyLoadedCtor<?> lazy) {
        Slot<?, ?, ?> slot = globalThis.getMap().query(name, 0);
        if (slot != null
                && slot.getDescriptor() instanceof LazySlotDescriptor
                && slot.getRawValue() == lazy) {
            return false;
        }
        if (detachedDefinitions == null) {
            detachedDefinitions = new HashSet<>();
        }
        return detachedDefinitions.add(name);
    }

    synchronized void reattachDefinition(String name) {
        detachedDefinitions.remove(name);
    }

    @Override
    void addLazilyInitializedValue(
            String name, int index, LazilyLoadedCtor<VarScope> init, int attributes) {
        var staging = staging();
        if (staging != null
                && index == 0
                && staging.stage(new LazySlotDescriptor<>(name, 0, (short) attributes), init)) {
            return;
        }
        globalThis.addLazilyInitializedValue(name, index, init, attributes);
    }

    @Override
    public void setAttributes(String name, int attributes) {
        if (super.get(name, this) != NOT_FOUND) {
            super.setAttributes(name, attributes);
        } else {
            globalThis.setAttributes(name, attributes);
        }
    }

    @Override
    public int getAttributes(String name) {
        if (super.get(name, this) != NOT_FOUND) {
            return super.getAttributes(name);
        } else {
            return globalThis.getAttributes(name);
        }
    }

    // Technically this is wrong, but there are currently tests that
    // depend const variable being defined on globalThis.
    //
    // In a compliant implementation const declarations should bind
    // the values on the global scope but not on the global object.

    @Override
    public boolean isConst(Context cx, String name) {
        if (cx.getLanguageVersion() >= Context.VERSION_ES6) {
            return super.isConst(cx, name);
        } else {
            return globalThis.isConst(cx, name);
        }
    }

    @Override
    public void putConst(Context cx, String name, VarScope start, Object value) {
        if (cx.getLanguageVersion() >= Context.VERSION_ES6) {
            super.putConst(cx, name, start, value);
        } else {
            globalThis.putConst(cx, name, globalThis, value);
        }
    }

    @Override
    public void defineConst(Context cx, String name, VarScope start) {
        if (cx.getLanguageVersion() >= Context.VERSION_ES6) {
            super.defineConst(cx, name, start);
        } else {
            globalThis.defineConst(cx, name, globalThis);
        }
    }

    public void defineFunctionProperties(
            VarScope scope, String[] names, Class<?> clazz, int attributes) {
        getGlobalThis().defineFunctionProperties(scope, names, clazz, attributes);
    }

    @Override
    public boolean setMutableBinding(String name, Object value, boolean strict) {
        if (getMap().query(name, 0) != null) {
            return super.setMutableBinding(name, value, strict);
        }
        // Like an object environment, check the global object has the binding without reading it
        if (!ScriptableObject.hasProperty(globalThis, name) && strict) {
            String msg = ScriptRuntime.getMessageById("msg.is.not.defined", name);
            throw ScriptRuntime.referenceError(msg);
        }
        return ScriptableObject.putProperty(globalThis, name, value);
    }
}
