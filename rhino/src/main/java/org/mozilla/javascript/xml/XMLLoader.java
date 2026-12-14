package org.mozilla.javascript.xml;

import org.mozilla.javascript.TopLevel;

/** This interface is used to load the XML implementation using the ServiceLoader pattern. */
public interface XMLLoader {
    void load(TopLevel scope, boolean sealed);

    XMLLib.Factory getFactory();
}
