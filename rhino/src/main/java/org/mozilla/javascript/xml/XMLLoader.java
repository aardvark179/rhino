package org.mozilla.javascript.xml;

import org.mozilla.javascript.InitContext;
import org.mozilla.javascript.TopLevel;

/** This interface is used to load the XML implementation using the ServiceLoader pattern. */
public interface XMLLoader {
    void load(TopLevel scope, boolean sealed);

    /** Loads the XML builtins; the lazy ones will see the configuration of {@code ic}. */
    default void load(InitContext ic, TopLevel scope) {
        load(scope, ic.isSealed());
    }

    XMLLib.Factory getFactory();
}
