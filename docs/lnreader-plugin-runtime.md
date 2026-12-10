# LNReader plugin runtime: supported libraries

LNReader plugins (v3.0.0 bundles) are CommonJS scripts that `require()` a handful of libraries. The app
provides them itself, in plain JS, in `LnReaderJsLibs.kt` (cheerio, dayjs, `@libs/pluginError`, `@libs/aes`)
and `LnReaderQuickJsRunner.SHIM_JS` (the `__require` registry plus `@libs/fetch`, `filterInputs`,
`novelStatus`, `isAbsoluteUrl`, `storage`, `htmlparser2`). Both runners evaluate the same `SHIM_JS`:

- `LnReaderWebViewRunner` is what the app uses for novel sources (headless WebView).
- `LnReaderQuickJsRunner` is the QuickJS path (used by tests; no DOM, no `URL`).

Because cheerio is implemented in pure JS on its own HTML parser (no `DOMParser`), it behaves the same in both.

## Unknown libraries

`require('<name>')` for anything not listed below throws `Error('Unsupported plugin library: <name>')`.
It used to return `{}`, which surfaced as `TypeError: (0, c.checkResponse) is not a function` /
`(0, a.load) is not a function` deep inside the plugin.

## What is supported

| Module | Used by (English plugins) | Support |
| --- | --- | --- |
| `@libs/fetch` | 238 | `fetchApi` (ok/status/url/headers.get/has/text/json/clone), `fetchText`. `arrayBuffer()` exists but the native bridge is text-only, so binary bodies (e.g. epub zips) are not preserved. No FormData bodies on the QuickJS path. |
| `cheerio` | 213 | See below. |
| `@libs/novelStatus` | 194 | Full. |
| `@libs/storage` | 103 | `storage.get/set/delete/clearAll/getAllKeys`, in memory for one plugin call (not persisted). `localStorage.get()` / `sessionStorage.get()` return `{}` (no web storage). |
| `@libs/filterInputs` | 77 | `FilterTypes` only. |
| `dayjs` | 63 | See below. `dayjs/plugin/*` and `dayjs/locale/*` resolve to no-ops. |
| `htmlparser2` | 37 | `Parser` only: handlers `onopentagname onattribute onopentag ontext oncomment onclosetag onend`, methods `write end pause resume reset parseComplete isVoidElement`, `startIndex/endIndex`. `pause()` stops further events (plugins use it to stop after the chapter div). |
| `@libs/pluginError` | 30 | Verbatim copy of the module bundled in the plugins: `PluginError`, `createPluginError`, `httpError`, `checkResponse(res, opts)`, `isChallengeHtml`, `assertNoChallenge`, `isPluginError`, `NovelStatus`. |
| `@libs/isAbsoluteUrl` | 4 | Full. |
| `@libs/aes` | 2 (wtrlab, fenrirrealm) | **AES-GCM only**: `gcm(key, nonce, aad?)` -> `{ encrypt, decrypt }` (noble-ciphers style, ciphertext+16 byte tag), 128/192/256-bit keys, verified against Node's crypto. `ecb/cbc/ctr/cfb/siv/gcmsiv` exist but throw "not implemented"; no CryptoJS-style `AES.decrypt(passphrase)`. |

### cheerio

`load(html, options?, isDocument?)` returns the `$` function. Like real cheerio, a document is wrapped in
`html/head/body` unless `isDocument === false`. Implemented:

- Selectors: tag, `*`, `#id`, `.class`, `[attr]`, `=  ~=  |=  ^=  $=  *=  !=` (and the `i` flag), the
  descendant / `>` / `+` / `~` combinators, `,`, `:first-child :last-child :only-child :nth-child() :nth-last-child()
  :first-of-type :last-of-type :only-of-type :nth-of-type() :empty :root :not() :is() :where() :has()` (incl. `:has(> x)`),
  `:contains() :icontains()`, `:checked :disabled :enabled :parent :header :link`, and the jQuery-style
  `:first :last :eq() :even :odd :gt() :lt()`. Other pseudo-classes throw `Unsupported selector pseudo-class`.
- Traversal: `find children contents parent parents parentsUntil closest next nextAll nextUntil prev prevAll prevUntil
  siblings first last eq get toArray slice splice index filter not has is add addBack end each map` (also iterable with `for...of`).
- Content/attributes: `text html outerHTML toString attr removeAttr prop data val hasClass addClass removeClass
  toggleClass css (get and set) serialize serializeArray extract`.
- Mutation: `remove detach empty append prepend after before appendTo prependTo insertAfter insertBefore replaceWith
  replaceAll wrap wrapAll wrapInner unwrap clone` (and `text(str)`, `html(str)`).
- `$`-level: `$.html([el])`, `$.xml()`, `$.text([el])`, `$.root()`, `$.contains`, `$.parseHTML`, `$.merge`, `$.extract`, `$.load`.
- `xmlMode: true` is honoured by `load` (case preserved, no void/implied tags, CDATA kept, `<x/>` output).
- Element properties read directly by plugins: `type name tagName attribs children parent prev next data` and the DOM
  aliases `nodeType childNodes parentNode firstChild nextSibling ...`.
- Calling a jQuery/cheerio method the shim does not have throws
  `cheerio method '.foo()' is not supported by the Animetail LNReader runtime` (instead of `x is not a function`).

All 63 public methods of cheerio 1.0's instance API exist. `cheerio-ops.js` / `cheerio-expected.json` (test resources)
run 106 operations (every method, with edge variants such as multi-element `parents`/`prevAll`) against both real
cheerio 1.0 and the shim; `LnReaderJsLibsTest` fails with the method name on any divergence.

Not implemented: `:visible/:hidden`, XML namespaces, `<template>`/`<noscript>` special parsing (parse5 quirks), and the full HTML5 error-recovery algorithm (the parser
handles void tags, raw `script/style`, implied `p/li/dt/dd/tr/td/th/option` end tags and an implied `tbody`).
In a differential test against real cheerio 1.0 the selector/traversal/serialization results matched on a
hand-written fixture; on four real web pages element counts differed by at most one `div`/`img` (noscript content).

### dayjs

`dayjs(input?, format?)` accepts nothing, a `Date`, a number (ms), an ISO-like string (`YYYY[-MM[-DD]][T| ]HH[:mm[:ss[.SSS]]][Z|+hh:mm]`,
otherwise `new Date(str)`), or a string plus a format (customParseFormat tokens `YYYY YY MMMM MMM MM M DD D Do HH H hh h mm m ss s SSS A a Z ZZ` and `[literal]`).
Instance: `isValid valueOf unix toDate toJSON toISOString clone year month date day hour minute second millisecond set add subtract startOf endOf
diff isBefore isAfter isSame format utcOffset locale utc local`. Static: `dayjs.extend` (no-op), `dayjs.unix`, `dayjs.locale`, `dayjs.isDayjs`, `dayjs.utc`
(local time; real UTC mode is not implemented). Verified against real dayjs 1.11 + customParseFormat in two time zones.

## Other globals (QuickJS path only)

`TextEncoder`, `TextDecoder`, `btoa`, `atob` are polyfilled when missing. `URL` is **not** (159 plugin call sites use it),
so QuickJS cannot run those plugins; the WebView already has all of them.

## Coverage scan

All 394 plugins of the v3.0.0 index (every language) were downloaded and every `.method(` that is part of cheerio's API was
counted; the only one not implemented at first was `addBack` (78 uses, e.g. FreeWebNovel's chapter parser), plus `splice`.
Then each plugin's `popularNovels/searchNovels/parseNovel/parseChapter` was run under the shim against canned pages
(2864 calls): no `... is not a function` from cheerio, htmlparser2 or dayjs remains. What still fails there is outside these
libraries: `FormData` / `fetch` globals and binary `arrayBuffer` bodies (QuickJS path only), and plugins that need real data.

## Maintaining

The JS in `LnReaderJsLibs.kt` writes `$` as `§` (restored at runtime) so Kotlin raw strings do not treat `$x` as a
template. Each constant must stay below the JVM's 64 KiB string-constant limit. Tests: `LnReaderJsLibsTest`
(runs the shipped shim in `node`; the expected cheerio output was generated with real cheerio 1.0: `new Function('__LOAD', ops + '; return __out')(require('cheerio').load)` when installed, and a full plugin run on QuickJS when libquickjs loads; each is skipped
when its engine is unavailable) and `LnReaderQuickJsRunnerTest`.

Smoke check done when this was written: all 136 of the 137 English plugins fetched (v3.0.0 bundles) execute their top level
and expose a plugin object under the shim (the other needs `Headers`, available in the WebView), and live calls to several
cheerio-based plugins returned real novel lists.
