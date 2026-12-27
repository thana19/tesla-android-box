// Tests when the page reloads itself after an app update. Run: node app/src/test/js/pageid.test.js
// It extracts the text between PAGE-ID-BEGIN and PAGE-ID-END from player.js, so it tests the shipped code.
'use strict';
const fs = require('fs');
const path = require('path');
const assert = require('assert');

const src = fs.readFileSync(path.join(__dirname, '../../main/assets/web/player.js'), 'utf8');
const a = src.indexOf('// PAGE-ID-BEGIN');
const b = src.indexOf('// PAGE-ID-END');
assert(a > 0 && b > a, 'markers not found');
const create = new Function(src.slice(a, b) + '; return pageIdWatch;')();

let n = 0;
function check(name, fn) { fn(); n++; }

check('the first id is only remembered, repeats do nothing', function () {
  const changed = create();
  assert.strictEqual(changed('aaaa'), false);
  assert.strictEqual(changed('aaaa'), false);
});
check('another id means the app has other page files', function () {
  const changed = create();
  changed('aaaa');
  assert.strictEqual(changed('bbbb'), true);
});
check('an app that sends no id never causes a reload', function () {
  const changed = create();
  assert.strictEqual(changed(undefined), false);
  assert.strictEqual(changed('aaaa'), false);
  assert.strictEqual(changed(undefined), false);
  assert.strictEqual(changed(''), false);
  assert.strictEqual(changed('aaaa'), false);
});

console.log('pageid.test.js: ' + n + ' checks passed');
