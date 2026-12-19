package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mozilla.javascript.testutils.Utils;

/**
 * Many threads changing one object, so that threads are often blocked on the lock of a map which is
 * replaced before they acquire it. No change may be lost.
 */
class ThreadSafeSlotMapReplacementStressTest {

    private static final int THREADS = 8;
    private static final int ROUNDS = 100;
    private static final int PER_THREAD = 32;

    private final ContextFactory factory =
            Utils.contextFactoryWithFeatures(Context.FEATURE_THREAD_SAFE_OBJECTS);
    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        executor = Executors.newFixedThreadPool(THREADS);
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        executor.shutdownNow();
        assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
    }

    private interface Task {
        void run(int thread) throws Exception;
    }

    private void runConcurrently(Task task) throws Exception {
        var barrier = new CyclicBarrier(THREADS);
        List<Future<Void>> futures = new ArrayList<>();
        for (int t = 0; t < THREADS; t++) {
            int thread = t;
            Callable<Void> c =
                    () -> {
                        try (var cx = factory.enterContext()) {
                            cx.setLanguageVersion(Context.VERSION_ES6);
                            barrier.await(10, TimeUnit.SECONDS);
                            task.run(thread);
                        }
                        return null;
                    };
            futures.add(executor.submit(c));
        }
        for (var f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
    }

    private ScriptableObject newObject(int initialProperties) {
        NativeObject obj;
        try (var cx = factory.enterContext()) {
            obj = new NativeObject();
        }
        for (int i = 0; i < initialProperties; i++) {
            obj.put("init" + i, obj, i);
        }
        assertInstanceOf(ThreadSafeCompactSlotMap.class, obj.getMap());
        return obj;
    }

    private static String key(int thread, int i) {
        return "p" + thread + "_" + i;
    }

    private static void assertUnlocked(ScriptableObject obj) {
        var lock = ((ThreadSafeCompactSlotMap<?, ?>) obj.getMap()).getLock();
        assertFalse(lock.isWriteLocked());
        assertFalse(lock.isReadLocked());
    }

    private void addConcurrently(int initialProperties) throws Exception {
        for (int r = 0; r < ROUNDS; r++) {
            var obj = newObject(initialProperties);
            runConcurrently(
                    t -> {
                        for (int i = 0; i < PER_THREAD; i++) {
                            obj.put(key(t, i), obj, t * 1000 + i);
                        }
                    });
            assertUnlocked(obj);
            assertEquals(initialProperties + THREADS * PER_THREAD, obj.getIds().length);
            for (int i = 0; i < initialProperties; i++) {
                assertEquals(i, obj.get("init" + i, obj));
            }
            for (int t = 0; t < THREADS; t++) {
                for (int i = 0; i < PER_THREAD; i++) {
                    assertEquals(t * 1000 + i, obj.get(key(t, i), obj), key(t, i));
                }
            }
        }
    }

    @Test
    void addingToEmptyObject() throws Exception {
        addConcurrently(0);
    }

    @Test
    void addingToSingleEntryObject() throws Exception {
        addConcurrently(1);
    }

    @Test
    void addingToRegularObject() throws Exception {
        addConcurrently(4);
    }

    @Test
    void settingWhileAddingConcurrently() throws Exception {
        for (int r = 0; r < ROUNDS; r++) {
            var obj = newObject(1);
            runConcurrently(
                    t -> {
                        for (int i = 0; i < PER_THREAD; i++) {
                            obj.put(key(t, i), obj, -1);
                            obj.put(key(t, i), obj, t * 1000 + i);
                        }
                    });
            assertUnlocked(obj);
            for (int t = 0; t < THREADS; t++) {
                for (int i = 0; i < PER_THREAD; i++) {
                    assertEquals(t * 1000 + i, obj.get(key(t, i), obj), key(t, i));
                }
            }
        }
    }

    @Test
    void settingOnNonExtensibleObject() throws Exception {
        for (int r = 0; r < ROUNDS; r++) {
            var obj = newObject(THREADS);
            obj.preventExtensions();
            runConcurrently(
                    t -> {
                        for (int i = 0; i < PER_THREAD; i++) {
                            obj.put("init" + t, obj, t * 1000 + i);
                            obj.put(key(t, i), obj, i);
                        }
                    });
            assertUnlocked(obj);
            assertEquals(THREADS, obj.getIds().length);
            for (int t = 0; t < THREADS; t++) {
                assertEquals(t * 1000 + PER_THREAD - 1, obj.get("init" + t, obj));
            }
        }
    }

    @Test
    void definingConcurrently() throws Exception {
        for (int r = 0; r < ROUNDS; r++) {
            var obj = newObject(0);
            runConcurrently(
                    t -> {
                        for (int i = 0; i < PER_THREAD; i++) {
                            obj.defineProperty(key(t, i), t * 1000 + i, ScriptableObject.EMPTY);
                        }
                    });
            assertUnlocked(obj);
            for (int t = 0; t < THREADS; t++) {
                for (int i = 0; i < PER_THREAD; i++) {
                    assertEquals(t * 1000 + i, obj.get(key(t, i), obj), key(t, i));
                }
            }
        }
    }

    @Test
    void addingAndDeletingOwnPropertiesConcurrently() throws Exception {
        for (int r = 0; r < ROUNDS; r++) {
            var obj = newObject(1);
            runConcurrently(
                    t -> {
                        for (int i = 0; i < PER_THREAD; i++) {
                            obj.put(key(t, i), obj, i);
                        }
                        for (int i = 0; i < PER_THREAD; i += 2) {
                            obj.delete(key(t, i));
                        }
                    });
            assertUnlocked(obj);
            assertEquals(0, obj.get("init0", obj));
            for (int t = 0; t < THREADS; t++) {
                for (int i = 0; i < PER_THREAD; i++) {
                    if (i % 2 == 0) {
                        assertFalse(obj.has(key(t, i), obj), key(t, i));
                    } else {
                        assertEquals(i, obj.get(key(t, i), obj), key(t, i));
                    }
                }
            }
        }
    }
}
