package org.mozilla.javascript.xmlimpl;

import org.mozilla.javascript.Initializable;
import org.mozilla.javascript.LazilyLoadedCtor;
import org.mozilla.javascript.ScopeObject;
import org.mozilla.javascript.xml.XMLLib;
import org.mozilla.javascript.xml.XMLLoader;

public class XMLLoaderImpl implements XMLLoader {
    @Override
    public void load(ScopeObject scope, boolean sealed) {
        Initializable init =
                (cx, s, sl) -> {
                    XMLLibImpl.init(cx, s, sl);
                    return null;
                };
        new LazilyLoadedCtor<>(scope, "XML", sealed, true, init);
        new LazilyLoadedCtor<>(scope, "XMLList", sealed, true, init);
        new LazilyLoadedCtor<>(scope, "Namespace", sealed, true, init);
        new LazilyLoadedCtor<>(scope, "QName", sealed, true, init);
    }

    @Override
    public XMLLib.Factory getFactory() {
        return XMLLib.Factory.create(XMLLibImpl.class.getName());
    }
}
