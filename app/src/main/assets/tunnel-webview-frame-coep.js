(() => {
    // Runs in a webview shell frame (…/pre/index.html on *.vscode-cdn.net). The shell adds vscode-coi
    // to its inner fake.html frame only when crossOriginIsolated is true, which WebView never reports,
    // so the inner frame would be blocked under the shell's COEP. Ask for the COEP variant instead.
    if (window === window.top || !/^https:\/\/[0-9a-v]{52}\.vscode-cdn\.net$/.test(location.origin) ||
        !/\/out\/vs\/workbench\/contrib\/webview\/browser\/pre\/index\.html$/.test(location.pathname)) return;
    const own = new URLSearchParams(location.search);
    if (!['https://vscode.dev', 'https://insiders.vscode.dev'].includes(own.get('parentOrigin'))) return;
    if (own.get('vscode-coi') !== '2' && own.get('vscode-coi') !== '3') return;
    const shellDir = location.pathname.replace(/index\.html$/, '');
    function withCoep(value) {
        let url;
        try { url = new URL(String(value), location.href); } catch (_) { return null; }
        if (url.origin !== location.origin || url.pathname !== shellDir + 'fake.html') return null;
        if (url.searchParams.get('vscode-coi')) return null;
        url.searchParams.set('vscode-coi', '2');
        return url.href;
    }
    const src = Object.getOwnPropertyDescriptor(HTMLIFrameElement.prototype, 'src');
    if (src && src.set) {
        Object.defineProperty(HTMLIFrameElement.prototype, 'src', {
            ...src,
            set(value) { src.set.call(this, withCoep(value) || value); },
        });
    }
    const setAttribute = Element.prototype.setAttribute;
    Element.prototype.setAttribute = function (name, value) {
        if (this instanceof HTMLIFrameElement && String(name).toLowerCase() === 'src') {
            const fixed = withCoep(value);
            if (fixed) value = fixed;
        }
        return setAttribute.call(this, name, value);
    };
})();
