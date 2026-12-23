const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', 'backup-export.js'), 'utf8');

function load() {
  const context = { window: {}, module: { exports: {} }, document: undefined, setInterval, clearInterval, setTimeout };
  vm.runInNewContext(source, context);
  return context;
}

test('backup adapter parses and collects only known frontend settings', () => {
  const { module } = load();
  const values = {
    'ndx-invest-frontend-v2-theme': 'dark',
    'ndx-invest-frontend-v2-strategy': JSON.stringify({ tiers: [{ drawdownThreshold: '10' }] }),
    'ndx-invest-fund-display-names': JSON.stringify({ 'yjb:1:2': '我的基金' }),
    'unrelated-secret': 'must-not-export',
  };
  const settings = module.exports.collectFrontendSettings({ getItem: key => values[key] ?? null });
  assert.deepEqual(JSON.parse(JSON.stringify(settings)), {
    'ndx-invest-frontend-v2-theme': 'dark',
    'ndx-invest-frontend-v2-strategy': { tiers: [{ drawdownThreshold: '10' }] },
    'ndx-invest-fund-display-names': { 'yjb:1:2': '我的基金' },
  });
});

test('backup adapter warns about plaintext and calls only the native export bridge', () => {
  assert.match(source, /备份文件是明文/);
  assert.match(source, /登录凭据、令牌和密钥不会导出/);
  assert.match(source, /NDXUiLocal\.exportBackup/);
  assert.equal(source.includes('fetch('), false);
});
