/* Production backup export. Injected by Android like production-read.js;
   the frozen index.html only provides the existing 备份 entry in 我的. */
(() => {
  'use strict';
  const SETTING_KEYS = [
    'ndx-invest-frontend-v2-theme',
    'ndx-invest-frontend-v2-palette',
    'ndx-invest-frontend-v2-strategy',
    'ndx-invest-fund-display-names',
    'ndx-fund-wallpapers',
  ];
  let lastResult = null;
  let exporting = false;

  function collectFrontendSettings(storage) {
    const settings = {};
    for (const key of SETTING_KEYS) {
      let value = null;
      try { value = storage ? storage.getItem(key) : null; } catch (_) { value = null; }
      if (value == null) continue;
      try { settings[key] = JSON.parse(value); } catch (_) { settings[key] = value; }
    }
    return settings;
  }

  function statusText() {
    if (exporting) return '正在准备备份，请在系统文件保存中选择位置…';
    return lastResult && lastResult.message ? lastResult.message : '';
  }

  function render() {
    const scroll = document.getElementById('settingsScroll');
    if (!scroll) return;
    scroll.classList.add('profile-information');
    scroll.innerHTML =
      '<section class="settings-card"><div class="profile-info-block">' +
      '<h2>导出完整备份</h2>' +
      '<p>将本机全部账本数据导出为单个 JSON 文件：持仓、初始投入、买入与卖出记录、撤销记录、定投计划、正式净值缓存、行情缓存、提醒与外观设置，以及旧版数据。</p>' +
      '<p>备份文件是明文，包含你的持仓和交易信息，请妥善保管，不要随意转发。登录凭据、令牌和密钥不会导出。</p>' +
      '</div></section>' +
      '<section class="settings-card">' +
      '<button type="button" class="profile-system-button" id="backupExportButton"' +
      (exporting ? ' disabled' : '') + '>导出备份文件 ›</button>' +
      '</section>' +
      '<p class="settings-footnote" id="backupExportStatus" role="status" aria-live="polite"></p>';
    const status = document.getElementById('backupExportStatus');
    if (status) status.textContent = statusText();
    const button = document.getElementById('backupExportButton');
    if (button) button.addEventListener('click', () => {
      if (exporting) return;
      if (!window.NDXUiLocal || typeof window.NDXUiLocal.exportBackup !== 'function') {
        lastResult = { ok: false, message: '当前环境不支持导出备份，请在 App 中操作。' };
        render();
        return;
      }
      exporting = true;
      lastResult = null;
      render();
      try {
        window.NDXUiLocal.exportBackup(JSON.stringify(collectFrontendSettings(window.localStorage)));
      } catch (_) {
        exporting = false;
        lastResult = { ok: false, message: '备份导出失败，请重试。' };
        render();
      }
    });
  }

  window.V2Backup = {
    receive(payload) {
      exporting = false;
      lastResult = payload || { ok: false, message: '备份导出失败，请重试。' };
      if (document.getElementById('settingsTitle')?.textContent === '备份') render();
    },
    collectFrontendSettings,
  };

  function install() {
    if (!window.V2App || typeof window.V2App.openProfileEntry !== 'function') return false;
    if (window.V2App.__ndxBackupInstalled) return true;
    const original = window.V2App;
    window.V2App = Object.freeze({
      ...original,
      __ndxBackupInstalled: true,
      openProfileEntry(title, trigger) {
        original.openProfileEntry(title, trigger);
        if (title === '备份') render();
      },
    });
    return true;
  }

  if (typeof document !== 'undefined') {
    if (!install()) {
      const timer = setInterval(() => { if (install()) clearInterval(timer); }, 50);
      setTimeout(() => clearInterval(timer), 10000);
    }
  }
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = { collectFrontendSettings, SETTING_KEYS };
  }
})();
