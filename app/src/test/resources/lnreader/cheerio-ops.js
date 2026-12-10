// Differential cheerio check: every op runs against real cheerio 1.0 (expected JSON generated once) and the shim.
// Regenerate cheerio-expected.json with: node -e (see docs/lnreader-plugin-runtime.md, "Maintaining").
var __html = `<!doctype html><html><body>
<div id="main" class="wrap"><h1>Title</h1>
<ul class="list"><li class="a">One</li><li class="b"><a href="/x" data-k="v">Two</a></li><li class="c">Three <span>3</span></li><li class="d">Four</li></ul>
<div class="txt">Intro <b>bold</b> tail<p>para <i>it</i> end</p>text after</div>
<form id="f"><input name="q" value="hello world"><input type="checkbox" name="c1" checked value="on"><input type="checkbox" name="c2" value="x"><input type="submit" name="go" value="Go"><select name="s"><option value="1">A</option><option value="2" selected>B</option></select><textarea name="t">tx</textarea></form>
<p style="color: red; margin: 0">styled</p></div></body></html>`;
var __ops = {
  addBack: $ => $('.txt').find('*').addBack().contents().filter((i, e) => e.type === 'text').map((i, e) => e.data).get(),
  addBackSel: $ => $('ul').find('li').addBack('ul').length,
  add: $ => $('li.a').add('li.c').length, after: $ => { $('li.a').after('<li>Z</li>'); return $('ul').html(); },
  append: $ => { $('ul').append('<li>N</li>', '<li>M</li>'); return $('ul').html(); }, appendTo: $ => { $('<li>AT</li>').appendTo('ul'); return $('ul').html(); },
  attr: $ => $('a').attr(), attrObj: $ => { $('a').attr({ x: '1', y: '2' }); return $('a')[0].attribs; },
  before: $ => { $('li.b').before('<li>B</li>'); return $('ul').html(); },
  children: $ => $('.txt').children().length, childrenSel: $ => $('.txt').children('p').length,
  clone: $ => { const c = $('li.a').clone(); c.text('X'); return [c.text(), $('li.a').text()]; },
  closest: $ => $('span').closest('ul').attr('class'), contents: $ => $('.txt').contents().map((i, e) => e.type).get(),
  css: $ => $('p[style]').css('color'), cssAll: $ => $('p[style]').css(), cssSet: $ => { $('p[style]').css('color', 'blue'); return $('p[style]').attr('style'); },
  cssObj: $ => { $('li.a').css({ color: 'red', margin: '1px' }); return $('li.a').attr('style'); },
  data: $ => $('a').data(), detach: $ => { $('li.a').remove(); return $('ul').children().length; },
  each: $ => { const o = []; $('li').each((i, e) => { o.push(i + $(e).text()) }); return o; }, empty: $ => { $('.txt').empty(); return $('.txt').html(); },
  end: $ => $('ul').find('li').end().length, eq: $ => $('li').eq(-1).text(),
  filter: $ => $('li').filter('.a,.b').length, filterFn: $ => $('li').filter((i) => i % 2).length, find: $ => $('.txt').find('b,i').length,
  findStar: $ => $('.txt').find('*').length, first: $ => $('li').first().text(), get: $ => $('li').get(-1).name, getAll: $ => $('li').get().length,
  has: $ => $('li').has('span').length, hasClass: $ => $('li.a').hasClass('a'), html: $ => $('li.b').html(), htmlSet: $ => { $('li.a').html('<u>u</u>'); return $('li.a').html(); },
  index: $ => $('li.c').index(), indexSel: $ => $('li.c').index('li'), indexEl: $ => $('li').index($('li.d')),
  insertAfter: $ => { $('<li>IA</li>').insertAfter('li.a'); return $('ul').html(); }, insertBefore: $ => { $('<li>IB</li>').insertBefore('li.a'); return $('ul').html(); },
  is: $ => [$('li.a').is('.a'), $('li.a').is('.b'), $('li.a').is((i, e) => e.name === 'li')], last: $ => $('li').last().text(),
  map: $ => $('li').map((i, e) => $(e).text()).get(), next: $ => $('li.a').next().text(), nextSel: $ => $('li.a').next('.c').length,
  nextAll: $ => $('li.a').nextAll().length, nextAllSel: $ => $('li.a').nextAll('.d').length, nextUntil: $ => $('li.a').nextUntil('.d').length,
  not: $ => $('li').not('.a').length, notFn: $ => $('li').not((i, e) => i == 0).length, parent: $ => $('a').parent().attr('class'),
  parents: $ => $('a').parents().map((i, e) => e.name).get(), parentsSel: $ => $('a').parents('div').length,
  parentsMulti: $ => $('a,span').parents().map((i, e) => e.name + (e.attribs.class || '')).get(),
  parentsUntil: $ => $('a').parentsUntil('#main').map((i, e) => e.name).get(),
  prepend: $ => { $('ul').prepend('<li>P</li>'); return $('ul').html(); }, prependTo: $ => { $('<li>PT</li>').prependTo('ul'); return $('ul').html(); },
  prev: $ => $('li.c').prev().text(), prevAll: $ => $('li.d').prevAll().map((i, e) => $(e).text()).get(), prevAllMulti: $ => $('li.c,li.d').prevAll().map((i, e) => $(e).text()).get(),
  prevUntil: $ => $('li.d').prevUntil('.a').map((i, e) => $(e).text()).get(),
  prop: $ => [$('a').prop('href'), $('li.a').prop('tagName'), $('li.a').prop('innerHTML'), $('li.a').prop('outerHTML')],
  propSet: $ => { $('li.a').prop('title', 't'); return $('li.a').attr('title'); },
  remove: $ => { $('li.b').remove(); return $('ul').html(); }, removeSel: $ => { $('li').remove('.a'); return $('li').length; },
  removeAttr: $ => { $('a').removeAttr('href'); return $('a')[0].attribs; }, removeClass: $ => { $('#main').removeClass('wrap'); return $('#main').attr('class'); },
  addClass: $ => { $('#main').addClass('x y'); return $('#main').attr('class'); }, toggleClass: $ => { $('#main').toggleClass('wrap'); $('#main').toggleClass('q'); return $('#main').attr('class'); },
  replaceWith: $ => { $('li.a').replaceWith('<li>R</li>'); return $('ul').html(); }, replaceWithNode: $ => { $('li.a').replaceWith($('li.d')); return $('ul').html(); },
  serializeArray: $ => $('#f').serializeArray(), serialize: $ => $('#f').serialize(), siblings: $ => $('li.b').siblings().length, siblingsSel: $ => $('li.b').siblings('.a').length,
  slice: $ => $('li').slice(1, 3).length, sliceNeg: $ => $('li').slice(-2).length, splice: $ => { const c = $('li'); const r = c.splice(0, 1); return [r.length, c.length]; },
  text: $ => $('.txt').text(), textSet: $ => { $('li.a').text('<b>'); return $('li.a').html(); }, toArray: $ => $('li').toArray().map(e => e.name),
  val: $ => [$('input[name=q]').val(), $('select').val(), $('textarea').val()], valSet: $ => { $('input[name=q]').val('n'); return $('input[name=q]').attr('value'); },
  unwrap: $ => { $('b').unwrap(); return $('.txt').html(); }, wrap: $ => { $('li.a').wrap('<div class="w"></div>'); return $('ul').html(); },
  wrapAll: $ => { $('li.a,li.b').wrapAll('<div class="wa"></div>'); return $('ul').html(); }, wrapInner: $ => { $('li.a').wrapInner('<em></em>'); return $('ul').html(); },
  extract: $ => $.extract({ t: 'h1', lis: [{ selector: 'li' }], link: { selector: 'a', value: 'href' } }),
  extractM: $ => $('#main').extract({ t: 'h1', n: ['li'] }),
  toString: $ => String($('li.a')), outerHTML: $ => $('li.a').toString(), iter: $ => { const o = []; for (const e of $('li')) o.push(e.name); return o; },
  parentsUntilMulti: $ => $('a,span').parentsUntil('#main').map((i, e) => e.name).get(), prevUntilMulti: $ => $('li.c,li.d').prevUntil('.a').map((i, e) => $(e).text()).get(), nextAllMulti: $ => $('li.b,li.a').nextAll().map((i, e) => $(e).text()).get(), siblingsMulti: $ => $('li.b,li.d').siblings().map((i, e) => $(e).text()).get(), closestMulti: $ => $('a,span').closest('li').length,
  length: $ => $('li').length, pushNone: $ => 0,
  mergeS: $ => $.merge([1], [2]), containsS: $ => $.contains($('ul')[0], $('li')[0]), rootS: $ => $.root().find('li').length, textS: $ => $.text($('li.a')), htmlS: $ => $.html($('li.a')),
  parseHTMLS: $ => $.parseHTML('<i>x</i>').length, xmlS: $ => typeof $.xml,
};
var __out = {};
Object.keys(__ops).forEach(function (k) {
    try { __out[k] = __ops[k](__LOAD(__html)); } catch (e) { __out[k] = 'ERR ' + e.message; }
});
