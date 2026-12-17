package org.mozilla.javascript.benchmarks;

import java.util.concurrent.TimeUnit;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.ScriptRuntime;
import org.mozilla.javascript.TopLevel;
import org.openjdk.jmh.annotations.*;

/**
 * Measures the cost of initializing the standard objects. Run with {@code PROFILERS=gc} to also
 * report the memory allocated per initialization ({@code gc.alloc.rate.norm}).
 */
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@BenchmarkMode(Mode.AverageTime)
public class StartupBenchmark {

    @State(Scope.Thread)
    public static class VersionState {
        @Param({"200", "180", "170"})
        public int languageVersion;

        Context cx;

        @Setup(Level.Trial)
        public void setup() {
            cx = Context.enter();
            cx.setLanguageVersion(languageVersion);
        }

        @TearDown(Level.Trial)
        public void tearDown() {
            cx.close();
        }
    }

    @State(Scope.Thread)
    public static class ES6State {
        Context cx;

        @Setup(Level.Trial)
        public void setup() {
            cx = Context.enter();
            cx.setLanguageVersion(Context.VERSION_ES6);
        }

        @TearDown(Level.Trial)
        public void tearDown() {
            cx.close();
        }
    }

    @State(Scope.Thread)
    public static class ThreadSafeState {
        Context cx;

        @Setup(Level.Trial)
        public void setup() {
            var factory =
                    new ContextFactory() {
                        @Override
                        protected boolean hasFeature(Context c, int featureIndex) {
                            return featureIndex == Context.FEATURE_THREAD_SAFE_OBJECTS
                                    || super.hasFeature(c, featureIndex);
                        }
                    };
            cx = factory.enterContext();
            cx.setLanguageVersion(Context.VERSION_ES6);
        }

        @TearDown(Level.Trial)
        public void tearDown() {
            cx.close();
        }
    }

    @Benchmark
    public Object startUpRhino() {
        try (Context cx = Context.enter()) {
            return cx.initStandardObjects();
        }
    }

    @Benchmark
    public Object initStandardObjects(VersionState state) {
        return state.cx.initStandardObjects();
    }

    @Benchmark
    public Object initSafeStandardObjects(VersionState state) {
        return state.cx.initSafeStandardObjects();
    }

    @Benchmark
    public Object initStandardObjectsSealed(VersionState state) {
        return state.cx.initStandardObjects(null, true);
    }

    @Benchmark
    public Object initSafeStandardObjectsSealed(VersionState state) {
        return state.cx.initSafeStandardObjects(null, true);
    }

    @Benchmark
    public Object initStandardObjectsThreadSafe(ThreadSafeState state) {
        return state.cx.initStandardObjects();
    }

    @Benchmark
    public Object initSafeStandardObjectsThreadSafe(ThreadSafeState state) {
        return state.cx.initSafeStandardObjects();
    }

    @Benchmark
    public Object initAndConstructMap(ES6State state) {
        Context cx = state.cx;
        TopLevel scope = cx.initStandardObjects();
        Function map = TopLevel.getBuiltinCtor(cx, scope, TopLevel.Builtins.Map);
        return map.construct(cx, scope, ScriptRuntime.emptyArgs);
    }

    @Benchmark
    public Object initAndGetGlobalMap(ES6State state) {
        Context cx = state.cx;
        TopLevel scope = cx.initStandardObjects();
        return scope.get("Map", scope);
    }
}
