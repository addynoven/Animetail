package eu.kanade.tachiyomi.source.novel

/**
 * JavaScript implementations of the libraries LNReader plugins `require()`, shared by both runners
 * ([LnReaderQuickJsRunner] and [LnReaderWebViewRunner]). Everything here is plain ES2015 with no DOM
 * dependency so it behaves identically under QuickJS and the WebView.
 *
 * In the sources below `§` stands for `$` (Kotlin raw strings would otherwise treat `$x` as a template);
 * [js] swaps it back. Each constant must stay under the JVM's 64 KiB constant limit.
 *
 * - [CHEERIO_JS]: cheerio subset (HTML parser, CSS selectors, jQuery-like API) - see docs/lnreader-plugin-runtime.md
 * - [DAYJS_JS]: dayjs subset
 * - [PLUGIN_ERROR_JS]: verbatim `@libs/pluginError` module from the LNReader plugin bundles
 * - [AES_JS]: `@libs/aes` (AES-GCM only)
 */
internal object LnReaderJsLibs {
    private fun js(s: String): String = s.replace('§', '$')

    val CHEERIO_JS: String = js(
"""
// cheerio-compatible subset: self-contained HTML parser, CSS selector engine and jQuery-like API.
// Pure JS (no DOM, no DOMParser) so it behaves the same under QuickJS and the WebView.
function __makeCheerio() {
    var VOID = { area: 1, base: 1, br: 1, col: 1, embed: 1, hr: 1, img: 1, input: 1, link: 1, meta: 1, param: 1, source: 1, track: 1, wbr: 1 };
    var RAW = { script: 1, style: 1 };
    var HEAD_TAGS = { title: 1, meta: 1, link: 1, base: 1, style: 1, script: 1, noscript: 1 };
    var CLOSES = {
        li: { li: 1 }, dt: { dt: 1, dd: 1 }, dd: { dt: 1, dd: 1 }, option: { option: 1 }, optgroup: { optgroup: 1, option: 1 },
        tr: { tr: 1, td: 1, th: 1 }, td: { td: 1, th: 1 }, th: { td: 1, th: 1 },
        thead: { tbody: 1, tfoot: 1, tr: 1, td: 1, th: 1 }, tbody: { thead: 1, tbody: 1, tfoot: 1, tr: 1, td: 1, th: 1 }
    };
    var CLOSES_P = { address: 1, article: 1, aside: 1, blockquote: 1, div: 1, dl: 1, fieldset: 1, figure: 1, footer: 1, form: 1, h1: 1, h2: 1, h3: 1, h4: 1, h5: 1, h6: 1, header: 1, hr: 1, main: 1, nav: 1, ol: 1, p: 1, pre: 1, section: 1, table: 1, ul: 1 };
    var NAMED = {
        amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: '\u00a0', hellip: '\u2026', mdash: '\u2014', ndash: '\u2013',
        lsquo: '\u2018', rsquo: '\u2019', ldquo: '\u201c', rdquo: '\u201d', sbquo: '\u201a', bdquo: '\u201e', copy: '\u00a9', reg: '\u00ae',
        trade: '\u2122', laquo: '\u00ab', raquo: '\u00bb', bull: '\u2022', middot: '\u00b7', times: '\u00d7', divide: '\u00f7', deg: '\u00b0',
        euro: '\u20ac', pound: '\u00a3', yen: '\u00a5', cent: '\u00a2', sect: '\u00a7', para: '\u00b6', plusmn: '\u00b1', frac12: '\u00bd',
        larr: '\u2190', rarr: '\u2192', uarr: '\u2191', darr: '\u2193', ensp: '\u2002', emsp: '\u2003', thinsp: '\u2009', zwnj: '\u200c', zwj: '\u200d',
        shy: '\u00ad', iexcl: '\u00a1', iquest: '\u00bf', eacute: '\u00e9', egrave: '\u00e8', agrave: '\u00e0', aacute: '\u00e1', ccedil: '\u00e7',
        ntilde: '\u00f1', uuml: '\u00fc', ouml: '\u00f6', auml: '\u00e4', oacute: '\u00f3', iacute: '\u00ed', uacute: '\u00fa'
    };

    function fromCode(n) {
        if (!(n > 0) || n > 0x10ffff) return '\ufffd';
        if (n > 0xffff) { n -= 0x10000; return String.fromCharCode(0xd800 + (n >> 10), 0xdc00 + (n & 0x3ff)); }
        return String.fromCharCode(n);
    }
    function decode(s) {
        if (!s || s.indexOf('&') === -1) return s || '';
        return s.replace(/&(?:#(\d+)|#[xX]([0-9a-fA-F]+)|([a-zA-Z][a-zA-Z0-9]*));?/g, function (m, d, h, n) {
            if (d) return fromCode(parseInt(d, 10));
            if (h) return fromCode(parseInt(h, 16));
            return Object.prototype.hasOwnProperty.call(NAMED, n) ? NAMED[n] : m;
        });
    }

    // ---------- nodes ----------
    function Node(type) {
        this.type = type; this.parent = null; this.prev = null; this.next = null;
        if (type === 'text' || type === 'comment' || type === 'directive' || type === 'cdata') { this.data = ''; }
        else { this.name = ''; this.attribs = {}; this.children = []; }
    }
    function def(name, get) { Object.defineProperty(Node.prototype, name, { get: get, configurable: true }); }
    def('tagName', function () { return this.name; });
    def('nodeName', function () { return this.name ? this.name.toUpperCase() : (this.type === 'text' ? '#text' : '#comment'); });
    def('nodeType', function () { return this.type === 'text' ? 3 : this.type === 'comment' ? 8 : this.type === 'cdata' ? 4 : this.type === 'root' ? 9 : this.type === 'directive' ? 10 : 1; });
    def('childNodes', function () { return this.children; });
    def('parentNode', function () { return this.parent; });
    def('nextSibling', function () { return this.next; });
    def('previousSibling', function () { return this.prev; });
    def('firstChild', function () { return this.children ? this.children[0] || null : null; });
    def('lastChild', function () { return this.children ? this.children[this.children.length - 1] || null : null; });
    def('nodeValue', function () { return this.data; });
    function isTag(n) { return n && (n.type === 'tag' || n.type === 'script' || n.type === 'style'); }
    function relink(parent) {
        var c = parent.children;
        for (var i = 0; i < c.length; i++) { c[i].parent = parent; c[i].prev = i > 0 ? c[i - 1] : null; c[i].next = i < c.length - 1 ? c[i + 1] : null; }
    }
    function detach(n) {
        var p = n.parent;
        if (!p) return;
        var i = p.children.indexOf(n);
        if (i >= 0) { p.children.splice(i, 1); relink(p); }
        n.parent = null; n.prev = null; n.next = null;
    }
    function insert(parent, nodes, index) {
        nodes = nodes.slice();
        nodes.forEach(detach);
        var args = [index, 0].concat(nodes);
        parent.children.splice.apply(parent.children, args);
        relink(parent);
    }

    // ---------- parser ----------
    function parseAttrs(str, xml) {
        var attribs = {}, m, re = /([^\s=\/>"']+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+)))?/g;
        while ((m = re.exec(str)) !== null) {
            var k = xml ? m[1] : m[1].toLowerCase();
            if (Object.prototype.hasOwnProperty.call(attribs, k)) continue;
            attribs[k] = decode(m[2] !== undefined ? m[2] : (m[3] !== undefined ? m[3] : (m[4] || '')));
        }
        return attribs;
    }
    function parseFragment(html, xml) {
        var root = new Node('root');
        var stack = [root];
        var s = String(html == null ? '' : html), i = 0, len = s.length;
        function top() { return stack[stack.length - 1]; }
        function add(n) { var p = top(); n.parent = p; p.children.push(n); }
        function addText(t) {
            if (!t) return;
            var p = top(), last = p.children[p.children.length - 1];
            if (last && last.type === 'text') { last.data += t; return; }
            var n = new Node('text'); n.data = t; add(n);
        }
        while (i < len) {
            var lt = s.indexOf('<', i);
            if (lt === -1) { addText(decode(s.slice(i))); break; }
            if (lt > i) addText(decode(s.slice(i, lt)));
            if (s.substr(lt, 4) === '<!--') {
                var ec = s.indexOf('-->', lt + 4);
                var c = new Node('comment'); c.data = s.slice(lt + 4, ec === -1 ? len : ec); add(c);
                i = ec === -1 ? len : ec + 3; continue;
            }
            var next = s.charAt(lt + 1);
            if (xml && s.substr(lt, 9) === '<![CDATA[') {
                var ecd = s.indexOf(']]>', lt + 9);
                var cdn = new Node('cdata'); cdn.data = s.slice(lt + 9, ecd === -1 ? len : ecd); add(cdn);
                i = ecd === -1 ? len : ecd + 3; continue;
            }
            if (next === '!' || next === '?') {
                var e1 = s.indexOf('>', lt + 1);
                var dir = s.slice(lt + 1, e1 === -1 ? len : e1);
                if (/^!doctype/i.test(dir) || (xml && dir.charAt(0) === '?')) { var dn = new Node('directive'); dn.data = dir; if (xml) dn.raw = '<' + dir + '>'; add(dn); }
                i = e1 === -1 ? len : e1 + 1; continue;
            }
            if (next === '/') {
                var e2 = s.indexOf('>', lt + 2);
                if (e2 === -1) { addText(decode(s.slice(lt))); break; }
                var cn = s.slice(lt + 2, e2).trim().split(/\s+/)[0]; if (!xml) cn = cn.toLowerCase();
                i = e2 + 1;
                for (var k = stack.length - 1; k > 0; k--) {
                    if (stack[k].name === cn) { stack.length = k; break; }
                }
                continue;
            }
            if (!/[a-zA-Z]/.test(next)) { addText('<'); i = lt + 1; continue; }
            // find end of tag, respecting quotes
            var j = lt + 1, q = '';
            while (j < len) {
                var ch = s.charAt(j);
                if (q) { if (ch === q) q = ''; } else if (ch === '"' || ch === "'") q = ch; else if (ch === '>') break;
                j++;
            }
            if (j >= len) { addText(decode(s.slice(lt))); break; }
            var inner = s.slice(lt + 1, j); i = j + 1;
            var selfClose = inner.charAt(inner.length - 1) === '/';
            if (selfClose) inner = inner.slice(0, -1);
            var sp = inner.search(/[\s\/]/);
            var name = sp === -1 ? inner : inner.slice(0, sp);
            if (!xml) name = name.toLowerCase();
            var el = new Node(!xml && name === 'script' ? 'script' : !xml && name === 'style' ? 'style' : 'tag');
            el.name = name; el.attribs = parseAttrs(sp === -1 ? '' : inner.slice(sp), xml);
            if (xml) el.__xml = true;
            var cl = xml ? null : CLOSES[name];
            if (cl) { while (cl[top().name]) stack.length--; }
            else if (!xml && CLOSES_P[name] && top().name === 'p') stack.length--;
            if (!xml && name === 'tr' && top().name === 'table') {
                var tb = new Node('tag'); tb.name = 'tbody'; add(tb); stack.push(tb);
            }
            add(el);
            if ((!xml && VOID[name]) || selfClose && (xml || !RAW[name])) continue;
            if (!xml && RAW[name]) {
                var re2 = new RegExp('</' + name + '\\s*>', 'i'), rest = s.slice(i), cm = re2.exec(rest);
                var rawEnd = cm ? i + cm.index : len;
                if (rawEnd > i) { var t = new Node('text'); t.data = s.slice(i, rawEnd); t.parent = el; el.children.push(t); }
                i = cm ? rawEnd + cm[0].length : len;
                continue;
            }
            stack.push(el);
        }
        (function walk(n) { if (n.children) { relink(n); n.children.forEach(walk); } })(root);
        return root;
    }
    function parseDocument(html) {
        var root = parseFragment(html);
        var htmlEl = null, i;
        for (i = 0; i < root.children.length; i++) if (root.children[i].name === 'html') { htmlEl = root.children[i]; break; }
        var head = null, body = null;
        function mk(name, parent) { var n = new Node('tag'); n.name = name; n.parent = parent; return n; }
        if (!htmlEl) {
            htmlEl = mk('html', root); head = mk('head', htmlEl); body = mk('body', htmlEl);
            var kids = root.children, inHead = true;
            kids.forEach(function (n) {
                if (n.type === 'text' && !n.data.trim() && inHead && !body.children.length) return;
                if (n.name === 'head' && !head.children.length && !n.parent.__x) { head = n; n.parent = htmlEl; return; }
                if (n.name === 'body') { body = n; n.parent = htmlEl; inHead = false; return; }
                if (inHead && HEAD_TAGS[n.name]) { n.parent = head; head.children.push(n); return; }
                if (n.type === 'comment' && inHead) { n.parent = head; head.children.push(n); return; }
                inHead = false; n.parent = body; body.children.push(n);
            });
            htmlEl.children = [];
            [head, body].forEach(function (n) { if (htmlEl.children.indexOf(n) === -1) htmlEl.children.push(n); n.parent = htmlEl; });
            root.children = [htmlEl];
        } else {
            for (i = 0; i < htmlEl.children.length; i++) {
                if (htmlEl.children[i].name === 'head') head = head || htmlEl.children[i];
                else if (htmlEl.children[i].name === 'body') body = body || htmlEl.children[i];
            }
            if (!head) { head = mk('head', htmlEl); htmlEl.children.unshift(head); }
            if (!body) {
                body = mk('body', htmlEl);
                var rest2 = htmlEl.children.filter(function (n) { return n !== head && !(n.type === 'text' && !n.data.trim()); });
                htmlEl.children = [head, body];
                rest2.forEach(function (n) { n.parent = body; body.children.push(n); });
            }
        }
        (function walk(n) { if (n.children) { relink(n); n.children.forEach(walk); } })(root);
        return root;
    }

    // ---------- serializer ----------
    function escText(s) { return s.replace(/&/g, '&amp;').replace(/\u00a0/g, '&nbsp;').replace(/</g, '&lt;').replace(/>/g, '&gt;'); }
    function escAttr(s) { return s.replace(/&/g, '&amp;').replace(/\u00a0/g, '&nbsp;').replace(/"/g, '&quot;'); }
    function outer(n) {
        if (n.type === 'text') return n.parent && RAW[n.parent.name] ? n.data : escText(n.data);
        if (n.type === 'comment') return '<!--' + n.data + '-->';
        if (n.type === 'directive') return n.raw || '<!DOCTYPE html>';
        if (n.type === 'cdata') return '<![CDATA[' + n.data + ']]>';
        if (n.type === 'root') return inner(n);
        var a = '';
        for (var k in n.attribs) if (Object.prototype.hasOwnProperty.call(n.attribs, k)) a += ' ' + k + '="' + escAttr(String(n.attribs[k])) + '"';
        if (n.__xml) return n.children.length ? '<' + n.name + a + '>' + inner(n) + '</' + n.name + '>' : '<' + n.name + a + '/>';
        return '<' + n.name + a + '>' + (VOID[n.name] ? '' : inner(n) + '</' + n.name + '>');
    }
    function inner(n) { return (n.children || []).map(outer).join(''); }
    function textOf(n) {
        if (n.type === 'text' || n.type === 'cdata') return n.data;
        if (n.type === 'comment' || n.type === 'directive' || !n.children) return '';
        var out = '';
        for (var i = 0; i < n.children.length; i++) out += textOf(n.children[i]);
        return out;
    }

    // ---------- selectors ----------
    function Parser(src) { this.s = src; this.i = 0; }
    Parser.prototype.ws = function () { while (this.i < this.s.length && /\s/.test(this.s.charAt(this.i))) this.i++; };
    Parser.prototype.ident = function () {
        var m = /^(?:\\.|[\w\u00a0-\uffff-])+/.exec(this.s.slice(this.i));
        if (!m) throw new Error('Invalid selector: ' + this.s);
        this.i += m[0].length;
        return m[0].replace(/\\(.)/g, '§1');
    };
    Parser.prototype.group = function (relative) {
        var list = [];
        for (;;) {
            list.push(this.complex(relative));
            this.ws();
            if (this.s.charAt(this.i) === ',') { this.i++; continue; }
            return list;
        }
    };
    Parser.prototype.complex = function (relative) {
        this.ws();
        var parts = [], comb = ' ';
        if (relative && /[>+~]/.test(this.s.charAt(this.i))) { comb = this.s.charAt(this.i++); this.ws(); }
        else if (relative) comb = ' ';
        else comb = null;
        for (;;) {
            var comp = this.compound();
            comp.comb = comb;
            parts.push(comp);
            var had = this.i < this.s.length && /\s/.test(this.s.charAt(this.i));
            this.ws();
            var c = this.s.charAt(this.i);
            if (!c || c === ',' || c === ')') break;
            if (c === '>' || c === '+' || c === '~') { comb = c; this.i++; this.ws(); }
            else if (had) comb = ' ';
            else throw new Error('Invalid selector: ' + this.s);
        }
        return parts;
    };
    Parser.prototype.compound = function () {
        var c = { tag: null, tests: [] }, any = false;
        var ch = this.s.charAt(this.i);
        if (ch === '*') { this.i++; any = true; }
        else if (/[\w\\\u00a0-\uffff-]/.test(ch)) { c.tag = this.ident().toLowerCase(); any = true; }
        for (;;) {
            ch = this.s.charAt(this.i);
            if (ch === '.') { this.i++; c.tests.push({ k: 'class', v: this.ident() }); }
            else if (ch === '#') { this.i++; c.tests.push({ k: 'id', v: this.ident() }); }
            else if (ch === '[') { this.i++; c.tests.push(this.attr()); }
            else if (ch === ':') { this.i++; c.tests.push(this.pseudo()); }
            else break;
            any = true;
        }
        if (!any) throw new Error('Invalid selector: ' + this.s);
        return c;
    };
    Parser.prototype.attr = function () {
        this.ws();
        var name = this.ident().toLowerCase(); this.ws();
        var t = { k: 'attr', n: name, op: null, v: '', ci: false };
        var m = /^([~|^§*!]?=)/.exec(this.s.slice(this.i));
        if (m) {
            t.op = m[1]; this.i += m[1].length; this.ws();
            var q = this.s.charAt(this.i);
            if (q === '"' || q === "'") {
                var e = this.i + 1;
                while (e < this.s.length && this.s.charAt(e) !== q) { if (this.s.charAt(e) === '\\') e++; e++; }
                t.v = this.s.slice(this.i + 1, e).replace(/\\(.)/g, '§1'); this.i = e + 1;
            } else { var vm = /^[^\s\]]*/.exec(this.s.slice(this.i)); t.v = vm[0]; this.i += vm[0].length; }
            this.ws();
            if (/^[iI]/.test(this.s.charAt(this.i))) { t.ci = true; this.i++; this.ws(); }
        }
        if (this.s.charAt(this.i) !== ']') throw new Error('Invalid selector: ' + this.s);
        this.i++;
        return t;
    };
    Parser.prototype.balanced = function () {
        var depth = 1, st = this.i, q = '';
        while (this.i < this.s.length) {
            var ch = this.s.charAt(this.i);
            if (q) { if (ch === '\\') this.i++; else if (ch === q) q = ''; }
            else if (ch === '"' || ch === "'") q = ch;
            else if (ch === '(') depth++;
            else if (ch === ')') { depth--; if (!depth) break; }
            this.i++;
        }
        var body = this.s.slice(st, this.i); this.i++;
        return body;
    };
    Parser.prototype.pseudo = function () {
        var name = this.ident().toLowerCase();
        if (this.s.charAt(this.i) !== '(') return { k: 'pseudo', n: name };
        this.i++;
        var body = this.balanced();
        if (name === 'not' || name === 'is' || name === 'where' || name === 'matches' || name === 'has') {
            var sub = new Parser(body);
            return { k: 'pseudo', n: name === 'where' || name === 'matches' ? 'is' : name, sel: sub.group(name === 'has') };
        }
        if (name === 'contains' || name === 'icontains') {
            var b = body.trim();
            if ((b.charAt(0) === '"' || b.charAt(0) === "'") && b.charAt(b.length - 1) === b.charAt(0)) b = b.slice(1, -1);
            return { k: 'pseudo', n: name, v: b };
        }
        return { k: 'pseudo', n: name, arg: body.trim() };
    };
    function parseNth(arg) {
        arg = String(arg).toLowerCase().replace(/\s+/g, '');
        if (arg === 'odd') return [2, 1];
        if (arg === 'even') return [2, 0];
        var m = /^([+-]?\d*)n([+-]\d+)?§/.exec(arg);
        if (m) { var a = m[1] === '' || m[1] === '+' ? 1 : m[1] === '-' ? -1 : parseInt(m[1], 10); return [a, m[2] ? parseInt(m[2], 10) : 0]; }
        return [0, parseInt(arg, 10)];
    }
    function nthOk(ab, idx) { // idx is 1-based
        var a = ab[0], b = ab[1];
        if (a === 0) return idx === b;
        var n = (idx - b) / a;
        return n >= 0 && n === Math.floor(n);
    }
    function elemSiblings(el) {
        var p = el.parent; return p ? p.children.filter(isTag) : [el];
    }
    var POSITIONAL = { first: 1, last: 1, eq: 1, even: 1, odd: 1, gt: 1, lt: 1 };

    function testOne(el, t) {
        switch (t.k) {
            case 'class':
                return (' ' + (el.attribs['class'] || '').replace(/\s+/g, ' ') + ' ').indexOf(' ' + t.v + ' ') !== -1;
            case 'id': return el.attribs.id === t.v;
            case 'attr': {
                var has = Object.prototype.hasOwnProperty.call(el.attribs, t.n);
                if (!t.op) return has;
                var v = has ? String(el.attribs[t.n]) : null, w = t.v;
                if (t.op === '!=') return v === null || (t.ci ? v.toLowerCase() !== w.toLowerCase() : v !== w);
                if (v === null) return false;
                if (t.ci) { v = v.toLowerCase(); w = w.toLowerCase(); }
                switch (t.op) {
                    case '=': return v === w;
                    case '~=': return !!w && (' ' + v.replace(/\s+/g, ' ') + ' ').indexOf(' ' + w + ' ') !== -1;
                    case '|=': return v === w || v.indexOf(w + '-') === 0;
                    case '^=': return !!w && v.indexOf(w) === 0;
                    case '§=': return !!w && v.length >= w.length && v.lastIndexOf(w) === v.length - w.length;
                    case '*=': return !!w && v.indexOf(w) !== -1;
                }
                return false;
            }
            case 'pseudo': {
                switch (t.n) {
                    case 'first-child': return elemSiblings(el)[0] === el;
                    case 'last-child': { var s1 = elemSiblings(el); return s1[s1.length - 1] === el; }
                    case 'only-child': return elemSiblings(el).length === 1;
                    case 'nth-child': return nthOk(parseNth(t.arg), elemSiblings(el).indexOf(el) + 1);
                    case 'nth-last-child': { var s2 = elemSiblings(el); return nthOk(parseNth(t.arg), s2.length - s2.indexOf(el)); }
                    case 'first-of-type': return elemSiblings(el).filter(function (x) { return x.name === el.name; })[0] === el;
                    case 'last-of-type': { var s3 = elemSiblings(el).filter(function (x) { return x.name === el.name; }); return s3[s3.length - 1] === el; }
                    case 'only-of-type': return elemSiblings(el).filter(function (x) { return x.name === el.name; }).length === 1;
                    case 'nth-of-type': return nthOk(parseNth(t.arg), elemSiblings(el).filter(function (x) { return x.name === el.name; }).indexOf(el) + 1);
                    case 'empty': return !el.children.some(function (c) { return isTag(c) || (c.type === 'text' && c.data.length); });
                    case 'root': return !!el.parent && el.parent.type === 'root';
                    case 'contains': return textOf(el).indexOf(t.v) !== -1;
                    case 'icontains': return textOf(el).toLowerCase().indexOf(t.v.toLowerCase()) !== -1;
                    case 'not': return !matchesGroup(el, t.sel);
                    case 'is': return matchesGroup(el, t.sel);
                    case 'has': return hasMatch(el, t.sel);
                    case 'checked': return el.attribs.checked !== undefined || el.attribs.selected !== undefined;
                    case 'disabled': return el.attribs.disabled !== undefined;
                    case 'enabled': return el.attribs.disabled === undefined;
                    case 'parent': return el.children.length > 0;
                    case 'header': return /^h[1-6]§/.test(el.name);
                    case 'link': case 'any-link': return el.name === 'a' && el.attribs.href !== undefined;
                }
                if (POSITIONAL[t.n]) return true; // applied on the result set
                throw new Error('Unsupported selector pseudo-class :' + t.n);
            }
        }
        return false;
    }
    function matchCompound(el, c) {
        if (!isTag(el)) return false;
        if (c.tag && (el.__xml ? el.name.toLowerCase() : el.name) !== c.tag) return false;
        for (var i = 0; i < c.tests.length; i++) if (!testOne(el, c.tests[i])) return false;
        return true;
    }
    function prevElem(el) { var p = el.prev; while (p && !isTag(p)) p = p.prev; return p; }
    function matchFrom(el, parts, idx, scope) {
        var c = parts[idx];
        if (!matchCompound(el, c)) return false;
        if (idx === 0 && !c.comb) return true;
        var comb = c.comb, p;
        if (idx === 0) { // relative selector (inside :has): anchor is scope
            if (comb === '>') return el.parent === scope;
            if (comb === '+') return prevElem(el) === scope;
            if (comb === '~') { for (p = prevElem(el); p; p = prevElem(p)) if (p === scope) return true; return false; }
            for (p = el.parent; p; p = p.parent) if (p === scope) return true;
            return false;
        }
        if (comb === '>') return !!el.parent && isTag(el.parent) && matchFrom(el.parent, parts, idx - 1, scope);
        if (comb === '+') { p = prevElem(el); return !!p && matchFrom(p, parts, idx - 1, scope); }
        if (comb === '~') { for (p = prevElem(el); p; p = prevElem(p)) if (matchFrom(p, parts, idx - 1, scope)) return true; return false; }
        for (p = el.parent; p; p = p.parent) if (isTag(p) && matchFrom(p, parts, idx - 1, scope)) return true;
        return false;
    }
    function matchesGroup(el, group, scope) {
        for (var i = 0; i < group.length; i++) if (matchFrom(el, group[i], group[i].length - 1, scope)) return true;
        return false;
    }
    function descendants(root, out) {
        var kids = root.children || [];
        for (var i = 0; i < kids.length; i++) { if (isTag(kids[i])) { out.push(kids[i]); descendants(kids[i], out); } }
        return out;
    }
    function hasMatch(el, group) {
        var all = descendants(el, []);
        for (var i = 0; i < all.length; i++) {
            for (var g = 0; g < group.length; g++) {
                if (matchFrom(all[i], group[g], group[g].length - 1, el)) return true;
            }
        }
        return false;
    }
    var cache = {};
    function compile(sel) {
        if (!cache[sel]) { var p = new Parser(sel); var g = p.group(false); p.ws(); if (p.i < sel.length) throw new Error('Invalid selector: ' + sel); cache[sel] = g; }
        return cache[sel];
    }
    function positional(group, list) {
        // jQuery-style :first/:last/:eq(n)/:even/:odd/:gt/:lt applied to the result set of the compound that carries them.
        var out = list;
        group.forEach(function (parts) {
            parts.forEach(function (c) {
                c.tests.forEach(function (t) {
                    if (t.k !== 'pseudo' || !POSITIONAL[t.n]) return;
                    var n = parseInt(t.arg, 10);
                    out = out.filter(function (el, i) {
                        switch (t.n) {
                            case 'first': return i === 0;
                            case 'last': return i === out.length - 1;
                            case 'eq': return i === (n < 0 ? out.length + n : n);
                            case 'even': return i % 2 === 0;
                            case 'odd': return i % 2 === 1;
                            case 'gt': return i > n;
                            case 'lt': return i < n;
                        }
                        return true;
                    });
                });
            });
        });
        return out;
    }
    function select(sel, roots) {
        var group = compile(sel), seen = [], out = [];
        roots.forEach(function (r) {
            descendants(r, []).forEach(function (el) {
                if (seen.indexOf(el) === -1 && matchesGroup(el, group)) { seen.push(el); out.push(el); }
            });
        });
        return positional(group, out);
    }
    function matchesSel(el, sel) { return isTag(el) && matchesGroup(el, compile(sel)); }

    // ---------- Cheerio object ----------
    function uniq(list) {
        var out = [];
        for (var i = 0; i < list.length; i++) if (list[i] != null && out.indexOf(list[i]) === -1) out.push(list[i]);
        return out;
    }
    function docOrder(list) {
        if (list.length < 2) return list;
        var roots = [], idx = {};
        function top(n) { while (n.parent) n = n.parent; return n; }
        var tops = uniq(list.map(top));
        var order = [];
        tops.forEach(function (r) { order.push(r); descendants(r, order); });
        return list.slice().sort(function (a, b) { return order.indexOf(a) - order.indexOf(b); });
    }

    function revOrder(self, list) { return self.length > 1 ? docOrder(uniq(list)).reverse() : list; }
    function make(nodes, prevObj, root) {
        var o = Object.create(Cheerio.prototype);
        o.length = nodes.length;
        for (var i = 0; i < nodes.length; i++) o[i] = nodes[i];
        o.prevObject = prevObj; o._root = root;
        return o;
    }
    function Cheerio() {}
    Cheerio.prototype.cheerio = '[cheerio object]';
    Cheerio.prototype[Symbol.iterator] = function () {
        var self = this, i = 0;
        return { next: function () { return i < self.length ? { value: self[i++], done: false } : { value: undefined, done: true }; } };
    };
    var P = Cheerio.prototype;
    function arr(self) { return Array.prototype.slice.call(self, 0, self.length); }
    function derive(self, nodes) { return make(nodes, self, self._root); }
    function tagsOnly(self) { return arr(self).filter(function (n) { return isTag(n) || n.type === 'root'; }); }
    function filterBy(self, nodes, sel) {
        if (sel == null) return nodes;
        if (typeof sel === 'string') return nodes.filter(function (n) { return matchesSel(n, sel); });
        if (typeof sel === 'function') return nodes.filter(function (n, i) { return sel.call(n, i, n); });
        var set = sel.length !== undefined && !sel.type ? arr(sel) : [sel];
        return nodes.filter(function (n) { return set.indexOf(n) !== -1; });
    }

    P.get = function (i) { return i === undefined ? arr(this) : this[i < 0 ? this.length + i : i]; };
    P.toArray = function () { return arr(this); };
    P.eq = function (i) { var n = this[i < 0 ? this.length + i : i]; return derive(this, n ? [n] : []); };
    P.first = function () { return this.eq(0); };
    P.last = function () { return this.eq(-1); };
    P.slice = function (a, b) { return derive(this, arr(this).slice(a, b)); };
    P.index = function (sel) {
        if (!this.length) return -1;
        if (sel === undefined) { var n = this[0]; return n.parent ? n.parent.children.filter(isTag).indexOf(n) : 0; }
        if (typeof sel === 'string') return select(sel, [this._root]).indexOf(this[0]);
        var needle = sel.length !== undefined && !sel.type ? sel[0] : sel;
        return arr(this).indexOf(needle);
    };
    P.end = function () { return this.prevObject || make([], null, this._root); };
    P.find = function (sel) {
        if (sel && typeof sel !== 'string') {
            var set = sel.length !== undefined && !sel.type ? arr(sel) : [sel];
            var all = []; tagsOnly(this).forEach(function (r) { descendants(r, all); });
            return derive(this, set.filter(function (n) { return all.indexOf(n) !== -1; }));
        }
        return derive(this, docOrder(uniq(select(String(sel), tagsOnly(this)))));
    };
    P.children = function (sel) {
        var out = [];
        tagsOnly(this).forEach(function (n) { n.children.forEach(function (c) { if (isTag(c)) out.push(c); }); });
        return derive(this, filterBy(this, uniq(out), sel));
    };
    P.contents = function () {
        var out = []; arr(this).forEach(function (n) { if (n.children) out = out.concat(n.children); });
        return derive(this, uniq(out));
    };
    P.parent = function (sel) {
        var out = arr(this).map(function (n) { return n.parent && n.parent.type !== 'root' ? n.parent : null; });
        return derive(this, filterBy(this, uniq(out), sel));
    };
    P.parents = function (sel) {
        var out = [];
        arr(this).forEach(function (n) { for (var p = n.parent; p && p.type !== 'root'; p = p.parent) out.push(p); });
        return derive(this, filterBy(this, revOrder(this, uniq(out)), sel));
    };
    P.parentsUntil = function (until, sel) {
        var out = [];
        arr(this).forEach(function (n) {
            for (var p = n.parent; p && p.type !== 'root'; p = p.parent) {
                if (until && (typeof until === 'string' ? matchesSel(p, until) : arr(until.length !== undefined ? until : [until]).indexOf(p) !== -1)) break;
                out.push(p);
            }
        });
        return derive(this, filterBy(this, revOrder(this, uniq(out)), sel));
    };
    P.closest = function (sel) {
        var out = [];
        arr(this).forEach(function (n) {
            for (var p = n; p && p.type !== 'root'; p = p.parent) {
                if (isTag(p) && (typeof sel === 'string' ? matchesSel(p, sel) : (sel.length !== undefined ? arr(sel) : [sel]).indexOf(p) !== -1)) { out.push(p); break; }
            }
        });
        return derive(this, uniq(out));
    };
    function sib(n, dir) { var p = dir > 0 ? n.next : n.prev; while (p && !isTag(p)) p = dir > 0 ? p.next : p.prev; return p; }
    P.next = function (sel) { return derive(this, filterBy(this, uniq(arr(this).map(function (n) { return sib(n, 1); })), sel)); };
    P.prev = function (sel) { return derive(this, filterBy(this, uniq(arr(this).map(function (n) { return sib(n, -1); })), sel)); };
    function walkSibs(self, dir, until, sel, untilMode) {
        var out = [];
        arr(self).forEach(function (n) {
            for (var p = sib(n, dir); p; p = sib(p, dir)) {
                if (untilMode && until && (typeof until === 'string' ? matchesSel(p, until) : arr(until.length !== undefined ? until : [until]).indexOf(p) !== -1)) break;
                out.push(p);
            }
        });
        out = uniq(out);
        return derive(self, filterBy(self, out, sel));
    }
    P.nextAll = function (sel) { return walkSibs(this, 1, null, sel, false); };
    P.prevAll = function (sel) { return walkSibs(this, -1, null, sel, false); };
    P.nextUntil = function (until, sel) { return walkSibs(this, 1, until, sel, true); };
    P.prevUntil = function (until, sel) { return walkSibs(this, -1, until, sel, true); };
    P.siblings = function (sel) {
        var out = [];
        tagsOnly(this).forEach(function (n) {
            if (n.parent) n.parent.children.forEach(function (c) { if (isTag(c) && c !== n) out.push(c); });
        });
        return derive(this, filterBy(this, docOrder(uniq(out)), sel));
    };
    P.filter = function (sel) { return derive(this, filterBy(this, arr(this), sel)); };
    P.not = function (sel) {
        var keep = filterBy(this, arr(this), sel);
        return derive(this, arr(this).filter(function (n) { return keep.indexOf(n) === -1; }));
    };
    P.has = function (sel) {
        return derive(this, tagsOnly(this).filter(function (n) {
            if (typeof sel === 'string') return select(sel, [n]).length > 0;
            var set = sel.length !== undefined ? arr(sel) : [sel], all = descendants(n, []);
            return set.some(function (x) { return all.indexOf(x) !== -1; });
        }));
    };
    P.is = function (sel) {
        if (typeof sel === 'function') return arr(this).some(function (n, i) { return sel.call(n, i, n); });
        return filterBy(this, arr(this), sel).length > 0;
    };
    P.add = function (sel, ctx) {
        var more;
        if (typeof sel === 'string') more = select(sel, ctx ? arr(ctx) : [this._root]);
        else more = sel && sel.length !== undefined && !sel.type ? arr(sel) : [sel];
        return derive(this, docOrder(uniq(arr(this).concat(more))));
    };
    P.each = function (fn) {
        for (var i = 0; i < this.length; i++) if (fn.call(this[i], i, this[i]) === false) break;
        return this;
    };
    P.map = function (fn) {
        var out = [];
        for (var i = 0; i < this.length; i++) {
            var r = fn.call(this[i], i, this[i]);
            if (r == null) continue;
            if (Array.isArray(r)) out = out.concat(r); else out.push(r);
        }
        return derive(this, out);
    };
    P.text = function (str) {
        if (str !== undefined) {
            var s = String(str);
            tagsOnly(this).forEach(function (n) { var t = new Node('text'); t.data = s; n.children.forEach(function (c) { c.parent = null; }); n.children = []; insert(n, [t], 0); });
            return this;
        }
        return arr(this).map(textOf).join('');
    };
    P.html = function (str) {
        if (str === undefined) { var n = this[0]; return n && n.children ? inner(n) : null; }
        var frag = typeof str === 'string' ? parseFragment(str) : null;
        tagsOnly(this).forEach(function (n) {
            n.children.forEach(function (c) { c.parent = null; });
            n.children = [];
            var kids = frag ? parseFragment(str).children : toNodes(str);
            insert(n, kids, 0);
        });
        return this;
    };
    P.outerHTML = function () { return this[0] ? outer(this[0]) : null; };
    P.toString = function () { return arr(this).map(outer).join(''); };
    P.attr = function (name, value) {
        if (name && typeof name === 'object') {
            var self = this;
            Object.keys(name).forEach(function (k) { self.attr(k, name[k]); });
            return this;
        }
        if (name === undefined) { var n0 = this[0]; return n0 && n0.attribs ? n0.attribs : undefined; }
        if (value === undefined) {
            var n = this[0];
            if (!n || !n.attribs) return undefined;
            if (Object.prototype.hasOwnProperty.call(n.attribs, name)) return n.attribs[name];
            var key = String(name).toLowerCase();
            return Object.prototype.hasOwnProperty.call(n.attribs, key) ? n.attribs[key] : undefined;
        }
        tagsOnly(this).forEach(function (n) {
            if (value === null) delete n.attribs[String(name).toLowerCase()];
            else n.attribs[String(name).toLowerCase()] = typeof value === 'function' ? String(value.call(n, 0, n.attribs[name])) : String(value);
        });
        return this;
    };
    P.removeAttr = function (name) {
        var names = String(name).split(/\s+/);
        tagsOnly(this).forEach(function (n) { names.forEach(function (k) { delete n.attribs[k.toLowerCase()]; }); });
        return this;
    };
    P.prop = function (name, value) {
        if (value !== undefined) return this.attr(name, value);
        var n = this[0];
        if (!n) return undefined;
        switch (name) {
            case 'tagName': case 'nodeName': return n.name ? n.name.toUpperCase() : undefined;
            case 'innerHTML': return inner(n);
            case 'outerHTML': return outer(n);
            case 'textContent': case 'innerText': return textOf(n);
            case 'checked': case 'selected': case 'disabled': return n.attribs && n.attribs[name] !== undefined;
            case 'className': return n.attribs && n.attribs['class'] || '';
            case 'href': case 'src': return n.attribs && n.attribs[name];
        }
        return n.attribs ? n.attribs[name] : undefined;
    };
    P.data = function (name, value) {
        var n = this[0];
        if (value !== undefined) { tagsOnly(this).forEach(function (x) { (x.__data || (x.__data = {}))[name] = value; }); return this; }
        if (!n || !n.attribs) return name === undefined ? {} : undefined;
        function conv(v) { try { return /^(?:true|false|null|-?\d+(?:\.\d+)?|[\[{].*[\]}])§/.test(v) ? JSON.parse(v) : v; } catch (e) { return v; } }
        function camel(k) { return k.replace(/-([a-z])/g, function (m, c) { return c.toUpperCase(); }); }
        var res = {};
        Object.keys(n.attribs).forEach(function (k) { if (k.indexOf('data-') === 0) res[camel(k.slice(5))] = conv(n.attribs[k]); });
        if (n.__data) Object.keys(n.__data).forEach(function (k) { res[k] = n.__data[k]; });
        return name === undefined ? res : res[name];
    };
    P.val = function (v) {
        if (v !== undefined) return this.attr('value', v);
        var n = this[0];
        if (!n) return undefined;
        if (n.name === 'textarea') return textOf(n);
        if (n.name === 'select') {
            var o = descendants(n, []).filter(function (x) { return x.name === 'option' && x.attribs.selected !== undefined; })[0] || descendants(n, []).filter(function (x) { return x.name === 'option'; })[0];
            return o ? (o.attribs.value !== undefined ? o.attribs.value : textOf(o)) : undefined;
        }
        return n.attribs ? n.attribs.value : undefined;
    };
    P.hasClass = function (cls) {
        return arr(this).some(function (n) { return n.attribs && (' ' + (n.attribs['class'] || '').replace(/\s+/g, ' ') + ' ').indexOf(' ' + cls + ' ') !== -1; });
    };
    P.addClass = function (cls) {
        var add = String(cls).split(/\s+/).filter(Boolean);
        tagsOnly(this).forEach(function (n) {
            var cur = (n.attribs['class'] || '').split(/\s+/).filter(Boolean);
            add.forEach(function (c) { if (cur.indexOf(c) === -1) cur.push(c); });
            n.attribs['class'] = cur.join(' ');
        });
        return this;
    };
    P.removeClass = function (cls) {
        var rm = cls === undefined ? null : String(cls).split(/\s+/).filter(Boolean);
        tagsOnly(this).forEach(function (n) {
            n.attribs['class'] = rm ? (n.attribs['class'] || '').split(/\s+/).filter(function (c) { return c && rm.indexOf(c) === -1; }).join(' ') : '';
        });
        return this;
    };
    P.toggleClass = function (cls, state) {
        var self = this;
        String(cls).split(/\s+/).filter(Boolean).forEach(function (c) {
            tagsOnly(self).forEach(function (n) {
                var has = §one(n).hasClass(c);
                if (state === undefined ? has : !state) §one(n).removeClass(c); else §one(n).addClass(c);
            });
        });
        return this;
    };
    function §one(n) { return make([n], null, null); }
    function styleMap(str) {
        var out = {};
        String(str || '').split(';').forEach(function (d) {
            var i = d.indexOf(':');
            if (i > 0) { var k = d.slice(0, i).trim(); if (k) out[k] = d.slice(i + 1).trim(); }
        });
        return out;
    }
    function styleStr(map) { return Object.keys(map).map(function (k) { return k + ': ' + map[k] + ';'; }).join(' '); }
    P.css = function (prop, val) {
        if (prop === undefined || (typeof prop === 'string' && val === undefined)) {
            var n = this[0];
            if (!n || !n.attribs) return undefined;
            var m = styleMap(n.attribs.style);
            return prop === undefined ? m : m[prop];
        }
        var set = typeof prop === 'object' ? prop : (function () { var o = {}; o[prop] = val; return o; })();
        tagsOnly(this).forEach(function (n, i) {
            var m = styleMap(n.attribs.style);
            Object.keys(set).forEach(function (k) {
                var v = typeof set[k] === 'function' ? set[k].call(n, i, m[k]) : set[k];
                if (v === null || v === undefined || v === '') delete m[k]; else m[k] = String(v);
            });
            var out = styleStr(m);
            if (out) n.attribs.style = out; else delete n.attribs.style;
        });
        return this;
    };
    P.detach = function (sel) { return this.remove(sel); };
    P.remove = function (sel) {
        var nodes = sel ? filterBy(this, arr(this), sel) : arr(this);
        nodes.forEach(detach);
        return this;
    };
    P.empty = function () {
        tagsOnly(this).forEach(function (n) { n.children.forEach(function (c) { c.parent = null; c.prev = c.next = null; }); n.children = []; });
        return this;
    };
    function toNodes(content, self) {
        var out = [];
        (Array.isArray(content) ? content : [content]).forEach(function (c) {
            if (c == null) return;
            if (typeof c === 'string') { out = out.concat(parseFragment(c).children); }
            else if (c instanceof Cheerio) { out = out.concat(arr(c)); }
            else if (c.type) out.push(c);
            else if (c.length !== undefined) out = out.concat(toNodes(Array.prototype.slice.call(c)));
        });
        return out;
    }
    function cloneNode(n) {
        var c = new Node(n.type);
        if (n.data !== undefined) c.data = n.data;
        if (n.__xml) c.__xml = true;
        if (n.name !== undefined) { c.name = n.name; c.attribs = {}; for (var k in n.attribs) c.attribs[k] = n.attribs[k]; c.children = n.children.map(cloneNode); relink(c); }
        return c;
    }
    function placeFor(self, content, where) {
        var targets = arr(self);
        targets.forEach(function (t, ti) {
            var nodes = toNodes(content);
            if (ti < targets.length - 1) nodes = nodes.map(cloneNode);
            if (where === 'append' && t.children) insert(t, nodes, t.children.length);
            else if (where === 'prepend' && t.children) insert(t, nodes, 0);
            else if ((where === 'after' || where === 'before') && t.parent) {
                nodes.forEach(detach);
                var i = t.parent.children.indexOf(t);
                insert(t.parent, nodes, where === 'after' ? i + 1 : i);
            }
        });
        return self;
    }
    P.append = function () { var a = arguments, s = this; Array.prototype.forEach.call(a, function (c) { placeFor(s, c, 'append'); }); return this; };
    P.prepend = function () { var a = arguments, s = this; Array.prototype.forEach.call(a, function (c) { placeFor(s, c, 'prepend'); }); return this; };
    P.after = function () { var a = arguments, s = this; Array.prototype.forEach.call(a, function (c) { placeFor(s, c, 'after'); }); return this; };
    P.before = function () { var a = arguments, s = this; Array.prototype.forEach.call(a, function (c) { placeFor(s, c, 'before'); }); return this; };
    P.appendTo = function (target) { §wrapTarget(target, this._root).append(this); return this; };
    P.prependTo = function (target) { §wrapTarget(target, this._root).prepend(this); return this; };
    function §wrapTarget(t, root) { return t instanceof Cheerio ? t : make(typeof t === 'string' ? select(t, [root]) : [t], null, root); }
    P.replaceWith = function (content) {
        arr(this).forEach(function (t) {
            if (!t.parent) return;
            var nodes = toNodes(typeof content === 'function' ? content.call(t, 0, t) : content);
            nodes.forEach(detach);
            var i = t.parent.children.indexOf(t), p = t.parent;
            p.children.splice(i, 1, ...nodes); relink(p);
            t.parent = null; t.prev = t.next = null;
        });
        return this;
    };
    P.wrap = function (w) {
        arr(this).forEach(function (t) {
            if (!t.parent) return;
            var wr = toNodes(typeof w === 'function' ? w.call(t, 0, t) : w)[0];
            if (!wr) return;
            wr = cloneNode(wr);
            var leaf = wr; while (descendantsFirst(leaf)) leaf = descendantsFirst(leaf);
            var p = t.parent, i = p.children.indexOf(t);
            p.children.splice(i, 1, wr); wr.parent = p; t.parent = null; relink(p);
            insert(leaf, [t], 0);
        });
        return this;
    };
    function descendantsFirst(n) { var c = n.children; for (var i = 0; c && i < c.length; i++) if (isTag(c[i])) return c[i]; return null; }
    P.clone = function () { return derive(this, arr(this).map(cloneNode)); };
    function formFields(self) {
        var out = [];
        arr(self).forEach(function (n) {
            if (!isTag(n)) return;
            if (n.name === 'form') descendants(n, []).forEach(function (c) { out.push(c); }); else out.push(n);
        });
        return out.filter(function (n) {
            if (!/^(input|select|textarea|keygen)§/.test(n.name) || n.attribs.disabled !== undefined || !n.attribs.name) return false;
            var t = String(n.attribs.type || '').toLowerCase();
            if (/^(submit|button|image|reset|file)§/.test(t)) return false;
            if (/^(checkbox|radio)§/.test(t) && n.attribs.checked === undefined) return false;
            return true;
        });
    }
    P.serializeArray = function () {
        var res = [];
        formFields(this).forEach(function (n) {
            var name = n.attribs.name;
            if (n.name === 'select') {
                var opts = descendants(n, []).filter(function (o) { return o.name === 'option' && o.attribs.selected !== undefined; });
                if (!opts.length) { var f = descendants(n, []).filter(function (o) { return o.name === 'option'; })[0]; if (f) opts = [f]; }
                opts.forEach(function (o) { res.push({ name: name, value: o.attribs.value !== undefined ? o.attribs.value : textOf(o) }); });
            } else {
                res.push({ name: name, value: n.name === 'textarea' ? textOf(n) : (n.attribs.value !== undefined ? n.attribs.value : '') });
            }
        });
        return res;
    };
    P.serialize = function () {
        return this.serializeArray().map(function (p) { return encodeURIComponent(p.name) + '=' + encodeURIComponent(p.value).replace(/%20/g, '+'); }).join('&');
    };
    P.addBack = function (sel) {
        return this.prevObject ? this.add(sel ? this.prevObject.filter(sel) : this.prevObject) : this;
    };
    P.insertAfter = function (target) { var t = §wrapTarget(target, this._root); t.after(this); return this; };
    P.insertBefore = function (target) { var t = §wrapTarget(target, this._root); t.before(this); return this; };
    P.replaceAll = function (target) { §wrapTarget(target, this._root).replaceWith(this); return this; };
    P.unwrap = function (sel) {
        this.parent(sel).not('body').each(function (i, p) {
            var kids = p.children.slice();
            §one(p).replaceWith(kids);
        });
        return this;
    };
    P.wrapInner = function (w) {
        tagsOnly(this).forEach(function (t, i) {
            var wr = toNodes(typeof w === 'function' ? w.call(t, i, t) : w)[0];
            if (!wr) return;
            wr = cloneNode(wr);
            var leaf = wr; while (descendantsFirst(leaf)) leaf = descendantsFirst(leaf);
            var kids = t.children.slice();
            insert(leaf, kids, leaf.children.length);
            insert(t, [wr], 0);
        });
        return this;
    };
    P.wrapAll = function (w) {
        var first = this[0];
        if (!first || !first.parent) return this;
        var wr = toNodes(typeof w === 'function' ? w.call(first, 0, first) : w)[0];
        if (!wr) return this;
        wr = cloneNode(wr);
        var leaf = wr; while (descendantsFirst(leaf)) leaf = descendantsFirst(leaf);
        var p = first.parent, i = p.children.indexOf(first);
        insert(p, [wr], i);
        insert(leaf, arr(this), leaf.children.length);
        return this;
    };
    P.splice = function () { return Array.prototype.splice.apply(this, arguments); };
    function extractValue(self, spec) {
        if (typeof spec === 'string') spec = { selector: spec, value: 'textContent' };
        var el = spec.selector ? self.find(spec.selector) : self;
        var v = spec.value === undefined ? 'textContent' : spec.value;
        function one(node) {
            var §n = §one(node);
            if (typeof v === 'function') return v(node, '', {});
            if (typeof v === 'string') {
                if (v === 'textContent') return §n.text();
                if (v === 'innerHTML') return §n.html();
                if (v === 'outerHTML') return §n.outerHTML();
                return §n.attr(v);
            }
            return extractObject(§n, v);
        }
        return one;
    }
    function extractObject(self, map) {
        var out = {};
        Object.keys(map).forEach(function (key) {
            var spec = map[key];
            if (Array.isArray(spec)) {
                var inner = spec[0], f = extractValue(self, inner);
                var els = (typeof inner === 'string' ? self.find(inner) : (inner.selector ? self.find(inner.selector) : self));
                out[key] = arr(els).map(f);
            } else {
                var els2 = typeof spec === 'string' ? self.find(spec) : (spec.selector ? self.find(spec.selector) : self);
                out[key] = els2.length ? extractValue(self, spec)(els2[0]) : undefined;
            }
        });
        return out;
    }
    P.extract = function (map) { return extractObject(this, map); };


    // Calling a cheerio/jQuery method we do not implement fails with a message naming it.
    var PASS = { type: 1, attribs: 1, parentNode: 1, nodeValue: 1, then: 1, catch: 1, finally: 1, toJSON: 1, inspect: 1, constructor: 1, nodeType: 1, tagName: 1, name: 1, nodeName: 1, asymmetricMatch: 1, length: 1, valueOf: 1, toString: 1, prevObject: 1, _root: 1 };
    Cheerio.prototype = new Proxy(P, {
        get: function (target, key, receiver) {
            if (key in target || typeof key !== 'string' || PASS[key] || /^\d+§/.test(key)) return Reflect.get(target, key, receiver);
            return function () { throw new Error("cheerio method '." + key + "()' is not supported by the Neon Manga LNReader runtime"); };
        }
    });
    Cheerio.prototype.constructor = Cheerio;

    function Doc(root, xml) {
        function §(sel, ctx) {
            if (sel == null || sel === '') return make([], null, root);
            if (typeof sel === 'string') {
                if (/^\s*</.test(sel)) return make(parseFragment(sel.trim(), xml).children, null, root);
                var roots;
                if (ctx === undefined || ctx === null) roots = [root];
                else if (typeof ctx === 'string') roots = select(ctx, [root]);
                else roots = ctx instanceof Cheerio ? arr(ctx) : (ctx.length !== undefined ? Array.prototype.slice.call(ctx) : [ctx]);
                return make(docOrder(uniq(select(sel, roots))), null, root);
            }
            if (sel instanceof Cheerio) return sel;
            if (typeof sel === 'function') { sel(); return make([], null, root); }
            if (Array.isArray(sel)) return make(sel, null, root);
            return make([sel], null, root);
        }
        §.html = function (sel, opts) {
            if (sel === undefined || sel === null || (sel && typeof sel === 'object' && !(sel instanceof Cheerio) && !sel.type)) return inner(root);
            var nodes = sel instanceof Cheerio ? arr(sel) : (Array.isArray(sel) ? sel : [sel]);
            return nodes.map(outer).join('');
        };
        §.xml = §.html;
        §.text = function (sel) { return sel ? (sel instanceof Cheerio ? arr(sel) : [sel]).map(textOf).join('') : textOf(root); };
        §.root = function () { return make([root], null, root); };
        §._root = root;
        §.contains = function (a, b) { for (var p = b && b.parent; p; p = p.parent) if (p === a) return true; return false; };
        §.parseHTML = function (h) { return parseFragment(h).children; };
        §.merge = function (a, b) { Array.prototype.push.apply(a, Array.prototype.slice.call(b)); return a; };
        §.extract = function (map) { return extractObject(§.root(), map); };
        §.fn = Cheerio.prototype;
        §.load = load;
        return §;
    }
    function load(html, options, isDocument) {
        var xml = !!(options && (options.xmlMode || options.xml));
        var frag = isDocument === false;
        if (html && typeof html === 'object' && html.type) return Doc(html, xml);
        return Doc(xml ? parseFragment(html, true) : frag ? parseFragment(html) : parseDocument(html), xml);
    }
    var lib = {
        load: load, loadBuffer: function (b) { return load(String(b)); },
        html: function (sel) { return outer(sel && sel.type ? sel : sel[0]); },
        text: function (sel) { return textOf(sel && sel.type ? sel : sel[0]); },
        contains: function (a, b) { for (var p = b && b.parent; p; p = p.parent) if (p === a) return true; return false; },
        merge: function (a, b) { return Array.prototype.concat.call(a, b); },
        parseHTML: function (h) { return parseFragment(h).children; },
        version: '1.0.0-shim'
    };
    // Plugins call both `(0, a.load)(html)` and `cheerio.load`; also `default` interop.
    lib.default = lib;
    lib.__esModule = true;
    lib.__internals = { parseFragment: parseFragment, parseDocument: parseDocument, outer: outer, inner: inner, select: select };
    return lib;
}
"""
    )

    val DAYJS_JS: String = js(
"""
// Small dayjs-compatible subset: parse (ISO, Date, ms, "YYYY-MM-DD" + custom format), format, add/subtract, startOf/endOf, diff, getters.
function __makeDayjs() {
    var MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
    var DAYS = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
    function pad(n, l) { n = String(Math.abs(n)); while (n.length < (l || 2)) n = '0' + n; return n; }
    function monthIndex(name) {
        var k = String(name).toLowerCase().slice(0, 3);
        for (var i = 0; i < 12; i++) if (MONTHS[i].toLowerCase().slice(0, 3) === k) return i;
        return -1;
    }
    function parseWithFormat(str, fmt) {
        var re = '', keys = [], i = 0;
        var tok = /\[([^\]]*)\]|YYYY|YY|MMMM|MMM|MM|M|DD|Do|D|HH|H|hh|h|mm|m|ss|s|SSS|A|a|ZZ|Z/g, m, last = 0;
        function lit(t) { return t.replace(/[.*+?^§{}()|[\]\\]/g, '\\§&'); }
        while ((m = tok.exec(fmt)) !== null) {
            re += lit(fmt.slice(last, m.index)); last = tok.lastIndex;
            var t = m[0];
            if (m[1] !== undefined) { re += lit(m[1]); continue; }
            keys.push(t);
            if (t === 'YYYY') re += '(\\d{4})';
            else if (t === 'YY') re += '(\\d{2})';
            else if (t === 'MMMM' || t === 'MMM') re += '([A-Za-z]+)';
            else if (t === 'A' || t === 'a') re += '([AaPp][Mm])';
            else if (t === 'SSS') re += '(\\d{1,3})';
            else if (t === 'Z' || t === 'ZZ') re += '([+-]\\d{2}:?\\d{2}|Z)';
            else if (t === 'Do') re += '(\\d{1,2})(?:st|nd|rd|th)?';
            else re += '(\\d{1,2})';
        }
        re += lit(fmt.slice(last));
        var r = new RegExp(re).exec(str);
        if (!r) return new Date(NaN);
        var y = new Date().getFullYear(), mo = 0, d = 1, h = 0, mi = 0, s = 0, ms = 0, pm = null, off = null;
        keys.forEach(function (k, idx) {
            var v = r[idx + 1];
            if (k === 'YYYY') y = +v; else if (k === 'YY') y = 2000 + +v;
            else if (k === 'MM' || k === 'M') mo = +v - 1;
            else if (k === 'MMM' || k === 'MMMM') mo = monthIndex(v);
            else if (k === 'DD' || k === 'D' || k === 'Do') d = +v;
            else if (k === 'HH' || k === 'H' || k === 'hh' || k === 'h') h = +v;
            else if (k === 'mm' || k === 'm') mi = +v; else if (k === 'ss' || k === 's') s = +v;
            else if (k === 'SSS') ms = +v;
            else if (k === 'A' || k === 'a') pm = v.toLowerCase() === 'pm';
            else if (k === 'Z' || k === 'ZZ') { if (v === 'Z') off = 0; else { var z = /([+-])(\d{2}):?(\d{2})/.exec(v); off = (z[1] === '-' ? -1 : 1) * (+z[2] * 60 + +z[3]); } }
        });
        if (pm !== null) { if (pm && h < 12) h += 12; if (!pm && h === 12) h = 0; }
        if (off !== null) return new Date(Date.UTC(y, mo, d, h, mi, s, ms) - off * 60000);
        return new Date(y, mo, d, h, mi, s, ms);
    }
    function parse(input, fmt) {
        if (input === undefined) return new Date();
        if (input === null) return new Date(NaN);
        if (input instanceof Dayjs) return new Date(input.§d.getTime());
        if (input instanceof Date) return new Date(input.getTime());
        if (typeof input === 'number') return new Date(input);
        if (typeof input === 'string') {
            if (fmt && typeof fmt === 'string') return parseWithFormat(input, fmt);
            var m = /^(\d{4})-?(\d{1,2})?-?(\d{1,2})?(?:[T\s](\d{1,2}):?(\d{2})?:?(\d{2})?[.,]?(\d+)?)?\s*(Z|[+-]\d{2}:?\d{2})?§/i.exec(input.trim());
            if (m && !/[a-y]/i.test(input.replace(/[TZ]/gi, ''))) {
                var args = [+m[1], (m[2] ? +m[2] : 1) - 1, m[3] ? +m[3] : 1, +(m[4] || 0), +(m[5] || 0), +(m[6] || 0), m[7] ? +String(m[7]).slice(0, 3).padEnd(3, '0') : 0];
                if (m[8]) {
                    var off = 0;
                    if (m[8].toUpperCase() !== 'Z') { var z = /([+-])(\d{2}):?(\d{2})/.exec(m[8]); off = (z[1] === '-' ? -1 : 1) * (+z[2] * 60 + +z[3]); }
                    return new Date(Date.UTC.apply(null, args) - off * 60000);
                }
                return new Date(args[0], args[1], args[2], args[3], args[4], args[5], args[6]);
            }
            return new Date(input);
        }
        return new Date(input);
    }
    function Dayjs(d) { this.§d = d; }
    var P = Dayjs.prototype;
    P.isValid = function () { return !isNaN(this.§d.getTime()); };
    P.valueOf = function () { return this.§d.getTime(); };
    P.unix = function () { return Math.floor(this.§d.getTime() / 1000); };
    P.toDate = function () { return new Date(this.§d.getTime()); };
    P.toJSON = function () { return this.isValid() ? this.toISOString() : null; };
    P.toISOString = function () { return this.§d.toISOString(); };
    P.toString = function () { return this.§d.toUTCString(); };
    P.clone = function () { return new Dayjs(new Date(this.§d.getTime())); };
    P.year = function (v) { return v === undefined ? this.§d.getFullYear() : this.set('year', v); };
    P.month = function (v) { return v === undefined ? this.§d.getMonth() : this.set('month', v); };
    P.date = function (v) { return v === undefined ? this.§d.getDate() : this.set('date', v); };
    P.day = function () { return this.§d.getDay(); };
    P.hour = function (v) { return v === undefined ? this.§d.getHours() : this.set('hour', v); };
    P.minute = function (v) { return v === undefined ? this.§d.getMinutes() : this.set('minute', v); };
    P.second = function (v) { return v === undefined ? this.§d.getSeconds() : this.set('second', v); };
    P.millisecond = function (v) { return v === undefined ? this.§d.getMilliseconds() : this.set('millisecond', v); };
    P.set = function (unit, v) {
        var d = new Date(this.§d.getTime());
        switch (norm(unit)) {
            case 'year': d.setFullYear(v); break; case 'month': d.setMonth(v); break; case 'date': d.setDate(v); break;
            case 'hour': d.setHours(v); break; case 'minute': d.setMinutes(v); break; case 'second': d.setSeconds(v); break; case 'millisecond': d.setMilliseconds(v); break;
        }
        return new Dayjs(d);
    };
    function norm(u) {
        u = String(u || 'ms');
        var map = { y: 'year', M: 'month', D: 'date', d: 'day', h: 'hour', m: 'minute', s: 'second', ms: 'millisecond', w: 'week' };
        if (map[u]) return map[u];
        u = u.toLowerCase().replace(/s§/, '');
        return u === 'day' ? 'day' : u === 'milliseconde' ? 'millisecond' : u;
    }
    P.add = function (n, unit) {
        n = +n; var u = norm(unit), d = new Date(this.§d.getTime());
        switch (u) {
            case 'year': d.setFullYear(d.getFullYear() + n); break;
            case 'month': { var day = d.getDate(); d.setDate(1); d.setMonth(d.getMonth() + n); d.setDate(Math.min(day, new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate())); break; }
            case 'week': d.setDate(d.getDate() + 7 * n); break;
            case 'day': case 'date': d.setDate(d.getDate() + n); break;
            case 'hour': d.setTime(d.getTime() + n * 3600000); break;
            case 'minute': d.setTime(d.getTime() + n * 60000); break;
            case 'second': d.setTime(d.getTime() + n * 1000); break;
            default: d.setTime(d.getTime() + n);
        }
        return new Dayjs(d);
    };
    P.subtract = function (n, unit) { return this.add(-n, unit); };
    P.startOf = function (unit) {
        var d = new Date(this.§d.getTime()), u = norm(unit);
        if (u === 'year') { d.setMonth(0, 1); d.setHours(0, 0, 0, 0); }
        else if (u === 'month') { d.setDate(1); d.setHours(0, 0, 0, 0); }
        else if (u === 'week') { d.setDate(d.getDate() - d.getDay()); d.setHours(0, 0, 0, 0); }
        else if (u === 'day' || u === 'date') d.setHours(0, 0, 0, 0);
        else if (u === 'hour') d.setMinutes(0, 0, 0);
        else if (u === 'minute') d.setSeconds(0, 0);
        else if (u === 'second') d.setMilliseconds(0);
        return new Dayjs(d);
    };
    P.endOf = function (unit) { var u = norm(unit); return this.startOf(unit).add(1, u === 'date' ? 'day' : u).subtract(1, 'millisecond'); };
    P.diff = function (other, unit, float) {
        var o = dayjs(other), ms = this.valueOf() - o.valueOf(), u = norm(unit), r;
        if (u === 'day' || u === 'date' || u === 'week') ms -= (o.utcOffset() - this.utcOffset()) * 60000;
        if (u === 'month' || u === 'year') {
            var mo = (this.year() - o.year()) * 12 + (this.month() - o.month());
            r = u === 'year' ? mo / 12 : mo;
        } else {
            var div = { week: 604800000, day: 86400000, date: 86400000, hour: 3600000, minute: 60000, second: 1000, millisecond: 1 }[u] || 1;
            r = ms / div;
        }
        return float ? r : (r < 0 ? Math.ceil(r) : Math.floor(r));
    };
    P.isBefore = function (o) { return this.valueOf() < dayjs(o).valueOf(); };
    P.isAfter = function (o) { return this.valueOf() > dayjs(o).valueOf(); };
    P.isSame = function (o, unit) { var a = unit ? this.startOf(unit) : this, b = unit ? dayjs(o).startOf(unit) : dayjs(o); return a.valueOf() === b.valueOf(); };
    P.utcOffset = function () { return -this.§d.getTimezoneOffset(); };
    P.locale = function () { return this; };
    P.local = function () { return this; };
    P.utc = function () { return this; };
    P.format = function (fmt) {
        if (!this.isValid()) return 'Invalid Date';
        var d = this.§d, f = fmt === undefined ? 'YYYY-MM-DDTHH:mm:ssZ' : String(fmt);
        var off = -d.getTimezoneOffset(), sign = off >= 0 ? '+' : '-', oh = pad(Math.floor(Math.abs(off) / 60)), om = pad(Math.abs(off) % 60);
        var h12 = d.getHours() % 12 || 12;
        var map = {
            YYYY: pad(d.getFullYear(), 4), YY: pad(d.getFullYear() % 100), MMMM: MONTHS[d.getMonth()], MMM: MONTHS[d.getMonth()].slice(0, 3),
            MM: pad(d.getMonth() + 1), M: String(d.getMonth() + 1), DD: pad(d.getDate()), D: String(d.getDate()),
            dddd: DAYS[d.getDay()], ddd: DAYS[d.getDay()].slice(0, 3), d: String(d.getDay()),
            HH: pad(d.getHours()), H: String(d.getHours()), hh: pad(h12), h: String(h12),
            mm: pad(d.getMinutes()), m: String(d.getMinutes()), ss: pad(d.getSeconds()), s: String(d.getSeconds()), SSS: pad(d.getMilliseconds(), 3),
            A: d.getHours() < 12 ? 'AM' : 'PM', a: d.getHours() < 12 ? 'am' : 'pm', ZZ: sign + oh + om, Z: sign + oh + ':' + om
        };
        return f.replace(/\[([^\]]*)\]|YYYY|YY|MMMM|MMM|MM|M|DD|D|dddd|ddd|d|HH|H|hh|h|mm|m|ss|s|SSS|A|a|ZZ|Z/g, function (t, esc) { return esc !== undefined ? esc : map[t]; });
    };
    function dayjs(input, fmt) { return new Dayjs(parse(input, fmt)); }
    dayjs.extend = function () { return dayjs; };
    dayjs.locale = function () { return 'en'; };
    dayjs.unix = function (s) { return new Dayjs(new Date(s * 1000)); };
    dayjs.isDayjs = function (x) { return x instanceof Dayjs; };
    dayjs.utc = dayjs;
    dayjs.default = dayjs;
    dayjs.__esModule = true;
    return dayjs;
}
"""
    )

    val PLUGIN_ERROR_JS: String = js(
"""
// Verbatim copy of the @libs/pluginError module bundled in LNReader plugins (v3.0.0).
function __makePluginError() {var e={};Object.defineProperty(e,"__esModule",{value:!0}),e.PluginError=e.NovelStatus=void 0,e.createPluginError=s,e.httpError=l,e.checkResponse=function(e,t){if(e.ok||(null==t?void 0:t.search)&&404===e.status)return e;if(404===e.status&&(null==t?void 0:t.notFoundCode))throw s(t.notFoundCode,{status:e.status,message:t.message,url:e.url||void 0});throw l(e.status,null==t?void 0:t.message,e.url||void 0)},e.isChallengeHtml=u,e.assertNoChallenge=function(t,r,a,n){if(o(a))throw s(e.PluginError.InvalidResponse,{message:n||"Site redirected to an app store; content is unavailable on the web.",url:a});if(u(t,r,a))throw s(e.PluginError.Captcha,{status:403,message:n,url:a||r})},e.isPluginError=function(e){if(!(e instanceof Error))return!1;var r=e.code;return"string"==typeof r&&-1!==t.indexOf(r)},e.NovelStatus={Unknown:"Unknown",Ongoing:"Ongoing",Completed:"Completed",Licensed:"Licensed",PublishingFinished:"Publishing Finished",Cancelled:"Cancelled",OnHiatus:"On Hiatus",STUB:"STUB",Inactive:"Inactive"},e.PluginError={Captcha:"Captcha error, please open in webview",Cloudflare:"Cloudflare is blocking requests. Try again later.",RateLimited:"Too many requests (429). Please try again later.",NotFound:"Content not found (404), it may have been removed from this source.",NovelNotFound:"Novel not found (404), it may have been removed from this source.",ChapterNotFound:"Chapter not found (404), it may have been removed from this source.",AuthRequired:"Authentication required. Please log in via WebView.",EmptyContent:"No readable content was found.",InvalidResponse:"Invalid response from source.",NetworkError:"Could not reach site, please try to open in webview."};var t=Object.keys(e.PluginError).map((function(t){return e.PluginError[t]})),r={401:e.PluginError.AuthRequired,403:e.PluginError.Cloudflare,404:e.PluginError.NotFound,429:e.PluginError.RateLimited,503:e.PluginError.Cloudflare},a=["bot verification","you are being redirected...","un instant...","one moment...","just a moment...","redirecting...","attention required! | cloudflare"],n=/^https?:\/\/(?:play\.google\.com|apps\.apple\.com)(?:[/?#]|§)/i;function o(e){return Boolean(e&&n.test(e))}function i(e){var t=e.match(/^https?:\/\/([^/?#]+)/i),r=(t?t[1]:"").toLowerCase().replace(/^www\./,"");if(!r)return"";var a=r.split(".");return a.length>1&&a.pop(),a.join(".")}function s(e,t){var r=(null==t?void 0:t.message)||e,a=new Error(r);return a.name="PluginError",a.code=e,void 0!==(null==t?void 0:t.status)&&(a.status=t.status),(null==t?void 0:t.url)&&(a.url=t.url),a}function l(t,a,n){var o,i=null!==(o=r[t])&&void 0!==o?o:e.PluginError.NetworkError,l=i===e.PluginError.NetworkError&&t?"Could not reach site (".concat(t,"), please try to open in webview."):i;return s(i,{status:t,message:a||l,url:n})}function u(e,t,r){if(o(r))return!1;if(t&&r){var n=i(t),s=i(r);if(n&&s&&n!==s)return!0}var l=e.match(/<title[^>]*>([^<]*)<\/title>/i),u=l?l[1].trim().toLowerCase():"";return!!u&&(-1!==a.indexOf(u)||/\bcloudflare\b/i.test(u))}return e}
"""
    )

    val AES_JS: String = js(
"""
// @libs/aes subset (noble-ciphers style): gcm(key, nonce, aad?) -> { encrypt(plain), decrypt(cipherWithTag) } on Uint8Array.
// Pure JS AES-128/192/256 + GCM. Other modes (ecb/cbc/ctr/...) are NOT implemented and throw.
function __makeAes() {
    var SBOX = new Uint8Array(256), RCON = [1, 2, 4, 8, 16, 32, 64, 128, 27, 54];
    (function () {
        var p = 1, q = 1;
        function rotl(x, n) { return ((x << n) | (x >> (8 - n))) & 0xff; }
        do {
            p = p ^ ((p << 1) & 0xff) ^ (p & 0x80 ? 0x1b : 0);
            q ^= q << 1; q ^= q << 2; q ^= q << 4; q &= 0xff; if (q & 0x80) q ^= 0x09;
            SBOX[p] = (q ^ rotl(q, 1) ^ rotl(q, 2) ^ rotl(q, 3) ^ rotl(q, 4) ^ 0x63) & 0xff;
        } while (p !== 1);
        SBOX[0] = 0x63;
    })();
    function xt(x) { return ((x << 1) ^ (x & 0x80 ? 0x1b : 0)) & 0xff; }
    function expandKey(key) {
        var nk = key.length / 4, rounds = nk + 6, w = new Uint8Array(16 * (rounds + 1));
        w.set(key);
        for (var i = nk; i < 4 * (rounds + 1); i++) {
            var t = [w[4 * i - 4], w[4 * i - 3], w[4 * i - 2], w[4 * i - 1]];
            if (i % nk === 0) { t = [SBOX[t[1]] ^ RCON[i / nk - 1], SBOX[t[2]], SBOX[t[3]], SBOX[t[0]]]; }
            else if (nk > 6 && i % nk === 4) t = [SBOX[t[0]], SBOX[t[1]], SBOX[t[2]], SBOX[t[3]]];
            for (var j = 0; j < 4; j++) w[4 * i + j] = w[4 * (i - nk) + j] ^ t[j];
        }
        return { w: w, rounds: rounds };
    }
    function encryptBlock(k, inp) {
        var s = new Uint8Array(16), i, r, w = k.w;
        for (i = 0; i < 16; i++) s[i] = inp[i] ^ w[i];
        for (r = 1; r <= k.rounds; r++) {
            var t = new Uint8Array(16);
            for (i = 0; i < 16; i++) t[i] = SBOX[s[i]];
            // shift rows (column-major state)
            var u = new Uint8Array(16);
            for (var c = 0; c < 4; c++) for (var rr = 0; rr < 4; rr++) u[4 * c + rr] = t[4 * ((c + rr) % 4) + rr];
            if (r < k.rounds) {
                for (c = 0; c < 4; c++) {
                    var a0 = u[4 * c], a1 = u[4 * c + 1], a2 = u[4 * c + 2], a3 = u[4 * c + 3];
                    t[4 * c] = xt(a0) ^ (xt(a1) ^ a1) ^ a2 ^ a3;
                    t[4 * c + 1] = a0 ^ xt(a1) ^ (xt(a2) ^ a2) ^ a3;
                    t[4 * c + 2] = a0 ^ a1 ^ xt(a2) ^ (xt(a3) ^ a3);
                    t[4 * c + 3] = (xt(a0) ^ a0) ^ a1 ^ a2 ^ xt(a3);
                }
                u = t;
            }
            for (i = 0; i < 16; i++) s[i] = u[i] ^ w[16 * r + i];
        }
        return s;
    }
    function toBytes(x, what) {
        if (x instanceof Uint8Array) return x;
        if (x && x.buffer instanceof ArrayBuffer && typeof x.byteLength === 'number') return new Uint8Array(x.buffer, x.byteOffset, x.byteLength);
        if (x instanceof ArrayBuffer) return new Uint8Array(x);
        if (Array.isArray(x)) return Uint8Array.from(x);
        throw new Error('@libs/aes: ' + what + ' must be a Uint8Array');
    }
    // GHASH over 128-bit blocks using 4x32-bit words (big endian), bitwise multiply in GF(2^128)
    function gmul(x, h) {
        var z = [0, 0, 0, 0], v = h.slice(0);
        for (var i = 0; i < 128; i++) {
            if ((x[i >> 5] >>> (31 - (i & 31))) & 1) { z[0] ^= v[0]; z[1] ^= v[1]; z[2] ^= v[2]; z[3] ^= v[3]; }
            var lsb = v[3] & 1;
            v[3] = (v[3] >>> 1) | (v[2] << 31); v[2] = (v[2] >>> 1) | (v[1] << 31); v[1] = (v[1] >>> 1) | (v[0] << 31); v[0] = v[0] >>> 1;
            if (lsb) v[0] ^= 0xe1000000;
        }
        return [z[0] >>> 0, z[1] >>> 0, z[2] >>> 0, z[3] >>> 0];
    }
    function words(b, off) { return [((b[off] << 24) | (b[off + 1] << 16) | (b[off + 2] << 8) | b[off + 3]) >>> 0, ((b[off + 4] << 24) | (b[off + 5] << 16) | (b[off + 6] << 8) | b[off + 7]) >>> 0, ((b[off + 8] << 24) | (b[off + 9] << 16) | (b[off + 10] << 8) | b[off + 11]) >>> 0, ((b[off + 12] << 24) | (b[off + 13] << 16) | (b[off + 14] << 8) | b[off + 15]) >>> 0]; }
    function ghash(h, data) { // data length multiple of 16
        var y = [0, 0, 0, 0];
        for (var o = 0; o < data.length; o += 16) {
            var b = words(data, o);
            y = gmul([(y[0] ^ b[0]) >>> 0, (y[1] ^ b[1]) >>> 0, (y[2] ^ b[2]) >>> 0, (y[3] ^ b[3]) >>> 0], h);
        }
        return y;
    }
    function padTo16(b) { var n = (16 - (b.length % 16)) % 16, out = new Uint8Array(b.length + n); out.set(b); return out; }
    function be64(n) { var o = new Uint8Array(8), hi = Math.floor(n / 4294967296), lo = n >>> 0; o[0] = hi >>> 24; o[1] = hi >>> 16; o[2] = hi >>> 8; o[3] = hi; o[4] = lo >>> 24; o[5] = lo >>> 16; o[6] = lo >>> 8; o[7] = lo; return o; }
    function concat() { var len = 0, i; for (i = 0; i < arguments.length; i++) len += arguments[i].length; var o = new Uint8Array(len), p = 0; for (i = 0; i < arguments.length; i++) { o.set(arguments[i], p); p += arguments[i].length; } return o; }
    function inc32(c) { var o = c.slice(0); for (var i = 15; i >= 12; i--) { o[i] = (o[i] + 1) & 0xff; if (o[i]) break; } return o; }
    function gcm(key, nonce, aad) {
        key = toBytes(key, 'key'); nonce = toBytes(nonce, 'nonce'); aad = aad ? toBytes(aad, 'aad') : new Uint8Array(0);
        if ([16, 24, 32].indexOf(key.length) === -1) throw new Error('@libs/aes: invalid key length ' + key.length);
        if (nonce.length < 1) throw new Error('@libs/aes: invalid nonce');
        var k = expandKey(key), h = words(encryptBlock(k, new Uint8Array(16)), 0), j0;
        if (nonce.length === 12) { j0 = new Uint8Array(16); j0.set(nonce); j0[15] = 1; }
        else { var jw = ghash(h, concat(padTo16(nonce), new Uint8Array(8), be64(nonce.length * 8))); j0 = new Uint8Array(16); for (var i = 0; i < 4; i++) { j0[4 * i] = jw[i] >>> 24; j0[4 * i + 1] = jw[i] >>> 16; j0[4 * i + 2] = jw[i] >>> 8; j0[4 * i + 3] = jw[i]; } }
        function ctr(data) {
            var out = new Uint8Array(data.length), c = inc32(j0);
            for (var o = 0; o < data.length; o += 16) {
                var ks = encryptBlock(k, c); c = inc32(c);
                for (var j = 0; j < 16 && o + j < data.length; j++) out[o + j] = data[o + j] ^ ks[j];
            }
            return out;
        }
        function tag(cipher) {
            var s = ghash(h, concat(padTo16(aad), padTo16(cipher), be64(aad.length * 8), be64(cipher.length * 8)));
            var ek = encryptBlock(k, j0), out = new Uint8Array(16);
            for (var i = 0; i < 4; i++) { var wv = (s[i] ^ words(ek, 0)[i]) >>> 0; out[4 * i] = wv >>> 24; out[4 * i + 1] = wv >>> 16; out[4 * i + 2] = wv >>> 8; out[4 * i + 3] = wv; }
            return out;
        }
        return {
            encrypt: function (plain) { var c = ctr(toBytes(plain, 'plaintext')); return concat(c, tag(c)); },
            decrypt: function (data) {
                data = toBytes(data, 'ciphertext');
                if (data.length < 16) throw new Error('aes/gcm: ciphertext is too short');
                var c = data.subarray(0, data.length - 16), t = data.subarray(data.length - 16), et = tag(c), bad = 0;
                for (var i = 0; i < 16; i++) bad |= t[i] ^ et[i];
                if (bad) throw new Error('aes/gcm: invalid ghash tag');
                return ctr(c);
            }
        };
    }
    function unsupported(name) { return function () { throw new Error('@libs/aes: ' + name + ' is not implemented (only gcm is available)'); }; }
    var lib = { gcm: gcm, ecb: unsupported('ecb'), cbc: unsupported('cbc'), ctr: unsupported('ctr'), cfb: unsupported('cfb'), siv: unsupported('siv'), gcmsiv: unsupported('gcmsiv') };
    lib.default = lib;
    return lib;
}
"""
    )
}
