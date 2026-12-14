package org.mozilla.javascript.xmlimpl;

import org.mozilla.javascript.TopLevel;
import org.mozilla.javascript.xml.XMLLib;
import org.mozilla.javascript.xml.XMLLoader;

public class XMLLoaderImpl implements XMLLoader {
    @Override
    public void load(TopLevel scope, boolean sealed) {
        defineBuiltin(scope, sealed, TopLevel.Builtins.XML);
        defineBuiltin(scope, sealed, TopLevel.Builtins.XMLList);
        defineBuiltin(scope, sealed, TopLevel.Builtins.Namespace);
        defineBuiltin(scope, sealed, TopLevel.Builtins.QName);
    }

    private static void defineBuiltin(TopLevel scope, boolean sealed, TopLevel.Builtins type) {
        scope.defineLazyBuiltin(
                type, sealed, (cx, s, sl) -> XMLLibImpl.initBuiltin(cx, s, sl, type));
    }

    @Override
    public XMLLib.Factory getFactory() {
        return XMLLib.Factory.create(XMLLibImpl.class.getName());
    }
}
