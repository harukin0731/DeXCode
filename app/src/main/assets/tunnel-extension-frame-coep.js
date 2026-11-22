(() => {
    if (window !== window.top || !['https://vscode.dev', 'https://insiders.vscode.dev'].includes(location.origin)) return;
    // WebView enforces the workbench's COEP but reports crossOriginIsolated=false, so VS Code leaves
    // vscode-coi off its CDN frames and the CDN serves them without COEP: they fail with
    // ERR_BLOCKED_BY_RESPONSE. Ask for the official COEP variant on the extension host frame and on
    // webview (extension panel) frames.
    const build = '\\/(stable|insider)\\/[a-f0-9]{40}\\/out\\/vs\\/workbench\\/';
    const extensionHost = new RegExp('^' + build + 'services\\/extensions\\/worker\\/webWorkerExtensionHostIframe\\.html$');
    const webview = new RegExp('^' + build + 'contrib\\/webview\\/browser\\/pre\\/index\\.html$');
    function withCoep(value) {
        let url;
        try { url = new URL(String(value), location.href); } catch (_) { return null; }
        if (url.protocol !== 'https:' || url.port || url.username || url.password ||
            url.searchParams.get('parentOrigin') !== location.origin) return null;
        const isHost = /^v--[0-9a-v]{52}\.vscode-cdn\.net$/.test(url.hostname) &&
            extensionHost.test(url.pathname) && url.searchParams.get('vscodeWebWorkerExtHostId');
        const isWebview = /^[0-9a-v]{52}\.vscode-cdn\.net$/.test(url.hostname) &&
            webview.test(url.pathname) && url.searchParams.get('id');
        if (!isHost && !isWebview) return null;
        const mode = url.searchParams.get('vscode-coi');
        if (mode === '2' || mode === '3') return null;
        url.searchParams.set('vscode-coi', mode === '1' ? '3' : '2');
        return url.href;
    }
    // Rewrite the URL before the frame starts loading, so it never loads the blocked variant.
    const setAttribute = Element.prototype.setAttribute;
    Element.prototype.setAttribute = function (name, value) {
        if (this instanceof HTMLIFrameElement && String(name).toLowerCase() === 'src') {
            const fixed = withCoep(value);
            if (fixed) value = fixed;
        }
        return setAttribute.call(this, name, value);
    };
    const src = Object.getOwnPropertyDescriptor(HTMLIFrameElement.prototype, 'src');
    if (src && src.set) {
        Object.defineProperty(HTMLIFrameElement.prototype, 'src', {
            ...src,
            set(value) { src.set.call(this, withCoep(value) || value); },
        });
    }
    // Fallback for frames whose URL was set some other way.
    function configure(frame) {
        if (!(frame instanceof HTMLIFrameElement)) return;
        const fixed = withCoep(frame.getAttribute('src') || '');
        if (fixed) setAttribute.call(frame, 'src', fixed);
    }
    new MutationObserver(records => {
        for (const record of records) {
            if (record.type === 'attributes') {
                configure(record.target);
                continue;
            }
            for (const node of record.addedNodes) {
                if (!(node instanceof Element)) continue;
                configure(node);
                node.querySelectorAll('iframe').forEach(configure);
            }
        }
    }).observe(document, { subtree: true, childList: true, attributes: true, attributeFilter: ['src'] });
})();
