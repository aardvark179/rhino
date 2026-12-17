package org.mozilla.javascript;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Records the layout of the standard objects (own keys in order, attributes, and the {@code name},
 * {@code length} and {@code arity} of every function reachable from the global object) and compares
 * it with a recorded baseline, so refactoring of how they are built can't change it.
 *
 * <p>To re-record, run with the environment variable {@code RHINO_RECORD_LAYOUT} set to the path of
 * the {@code layout} resource directory.
 */
class StandardObjectsLayoutTest {

    private static final String DUMP_SCRIPT =
            "(function(global) {\n"
                    + "  var out = [], seen = [];\n"
                    + "  function flags(d) {\n"
                    + "    var f = (d.enumerable ? 'E' : '-') + (d.configurable ? 'C' : '-');\n"
                    + "    if ('get' in d || 'set' in d) {\n"
                    + "      return f + ' accessor' + (d.get ? ' get' : '') + (d.set ? ' set' : '');\n"
                    + "    }\n"
                    + "    f += (d.writable ? 'W' : '-');\n"
                    + "    var v = d.value, t = typeof v;\n"
                    + "    if (t === 'number' || t === 'string' || t === 'boolean' || t === 'undefined'\n"
                    + "        || v === null || t === 'symbol') {\n"
                    + "      return f + ' ' + t + ' ' + String(v);\n"
                    + "    }\n"
                    + "    return f + ' ' + t;\n"
                    + "  }\n"
                    + "  function keysOf(o) {\n"
                    + "    var keys = Object.getOwnPropertyNames(o);\n"
                    + "    if (typeof Object.getOwnPropertySymbols === 'function') {\n"
                    + "      keys = keys.concat(Object.getOwnPropertySymbols(o));\n"
                    + "    }\n"
                    + "    return keys;\n"
                    + "  }\n"
                    + "  function dump(label, o, depth) {\n"
                    + "    for (var i = 0; i < seen.length; i++) if (seen[i] === o) return;\n"
                    + "    seen.push(o);\n"
                    + "    out.push('## ' + label);\n"
                    + "    var keys = keysOf(o), children = [];\n"
                    + "    for (var j = 0; j < keys.length; j++) {\n"
                    + "      var k = keys[j], d;\n"
                    + "      try { d = Object.getOwnPropertyDescriptor(o, k); } catch (e) {\n"
                    + "        out.push(String(k) + ' !' + e); continue;\n"
                    + "      }\n"
                    + "      out.push(String(k) + ' ' + flags(d));\n"
                    + "      var v = d.value;\n"
                    + "      if (depth > 0 && v !== null && (typeof v === 'object' || typeof v === 'function')) {\n"
                    + "        children.push([label + '.' + String(k), v]);\n"
                    + "      }\n"
                    + "    }\n"
                    + "    for (var c = 0; c < children.length; c++) {\n"
                    + "      dump(children[c][0], children[c][1], depth - 1);\n"
                    + "    }\n"
                    + "  }\n"
                    + "  dump('global', global, 3);\n"
                    + "  return out.join('\\n');\n"
                    + "})(this)";

    private record Config(
            String name, int version, boolean safe, boolean sealed, Set<Integer> on) {}

    private static final Config[] CONFIGS = {
        new Config("es6-full", Context.VERSION_ES6, false, false, Set.of()),
        new Config("es6-safe-sealed", Context.VERSION_ES6, true, true, Set.of()),
        new Config(
                "es6-threadsafe", 200, false, false, Set.of(Context.FEATURE_THREAD_SAFE_OBJECTS)),
        new Config("v180-v8", 180, false, false, Set.of(Context.FEATURE_V8_EXTENSIONS)),
        new Config("v170-safe", 170, true, false, Set.of()),
    };

    private static String dump(Config config) {
        var factory =
                new ContextFactory() {
                    @Override
                    protected boolean hasFeature(Context cx, int featureIndex) {
                        if (config.on().contains(featureIndex)) {
                            return true;
                        }
                        if (featureIndex == Context.FEATURE_THREAD_SAFE_OBJECTS
                                || featureIndex == Context.FEATURE_V8_EXTENSIONS) {
                            return false;
                        }
                        return super.hasFeature(cx, featureIndex);
                    }
                };
        try (Context cx = factory.enterContext()) {
            cx.setInterpretedMode(true);
            cx.setLanguageVersion(config.version());
            TopLevel scope =
                    config.safe()
                            ? cx.initSafeStandardObjects(null, config.sealed())
                            : cx.initStandardObjects(null, config.sealed());
            return (String) cx.evaluateString(scope, DUMP_SCRIPT, "layout", 1, null);
        }
    }

    private static String baseline(Config config) throws IOException {
        try (InputStream in =
                StandardObjectsLayoutTest.class.getResourceAsStream(
                        "layout/" + config.name() + ".txt")) {
            assertNotNull(in, "missing baseline for " + config.name());
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void layoutMatchesBaseline() throws IOException {
        String record = System.getenv("RHINO_RECORD_LAYOUT");
        for (Config config : CONFIGS) {
            String actual = dump(config) + "\n";
            if (record != null) {
                Path dir = Path.of(record);
                Files.createDirectories(dir);
                Files.writeString(dir.resolve(config.name() + ".txt"), actual);
            } else {
                assertEquals(baseline(config), actual, config.name());
            }
        }
    }
}
