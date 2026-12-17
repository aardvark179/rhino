package org.mozilla.javascript.xmlimpl;

import org.mozilla.javascript.Context;
import org.mozilla.javascript.InitContext;
import org.mozilla.javascript.TopLevel;
import org.mozilla.javascript.xml.XMLLib;
import org.mozilla.javascript.xml.XMLLoader;

public class XMLLoaderImpl implements XMLLoader {
    @Override
    public void load(TopLevel scope, boolean sealed) {
        load(InitContext.forContext(Context.getCurrentContext(), sealed), scope);
    }

    @Override
    public void load(InitContext ic, TopLevel scope) {
        defineBuiltin(ic, scope, TopLevel.Builtins.XML);
        defineBuiltin(ic, scope, TopLevel.Builtins.XMLList);
        defineBuiltin(ic, scope, TopLevel.Builtins.Namespace);
        defineBuiltin(ic, scope, TopLevel.Builtins.QName);
    }

    private static void defineBuiltin(InitContext ic, TopLevel scope, TopLevel.Builtins type) {
        scope.defineLazyBuiltin(
                ic,
                type,
                (lic, s) -> XMLLibImpl.initBuiltin(lic.getContext(), s, lic.isSealed(), type));
    }

    @Override
    public XMLLib.Factory getFactory() {
        return XMLLib.Factory.create(XMLLibImpl.class.getName());
    }
}
