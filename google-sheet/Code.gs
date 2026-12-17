/**
 * VFD Scanner — receiving script for the team's Google Sheet.
 *
 * Phones running the VFD Scanner app send each scan here. This script:
 *   - writes it to the tab for its model (new model = new tab), in the Dash table style
 *   - refuses a serial number that is already anywhere in the Sheet, unless the phone asks to replace it
 *   - saves the sticker photo in a "VFD Scanner Photos" folder next to the Sheet and links it
 * One request at a time (script lock), so two people can't log the same serial at the same moment.
 *
 * Setup: see SETUP.md in the app's repository.
 */

var HEADERS = ['Model', 'Serial number', 'Update code', 'Date scanned', 'Scanned by', 'City', 'Photo'];
var COL = { MODEL: 1, SERIAL: 2, CODE: 3, DATE: 4, BY: 5, CITY: 6, PHOTO: 7 };
var CITIES = ['Riyadh', 'Jeddah', 'Dammam'];
var WIDTHS = [190, 170, 110, 130, 130, 90, 100];
var PHOTO_FOLDER_NAME = 'VFD Scanner Photos';

// ---------------------------------------------------------------- menu

function onOpen() {
  SpreadsheetApp.getUi().createMenu('VFD Scanner')
    .addItem('Show connection code', 'showConnectionCode')
    .addItem('Make a new connection code (old phones stop working)', 'resetConnectionCode')
    .addToUi();
}

function token_() {
  var props = PropertiesService.getScriptProperties();
  var t = props.getProperty('TOKEN');
  if (!t) {
    t = Utilities.getUuid().replace(/-/g, '') + Utilities.getUuid().replace(/-/g, '').slice(0, 8);
    props.setProperty('TOKEN', t);
  }
  return t;
}

function showConnectionCode() {
  var ui = SpreadsheetApp.getUi();
  var url = ScriptApp.getService().getUrl();
  if (!url) {
    ui.alert('Deploy the script first:\nDeploy › New deployment › Web app (Execute as: Me, Who has access: Anyone).');
    return;
  }
  var code = url + '#' + token_();
  var html = HtmlService.createHtmlOutput(
    '<div style="font-family:Arial,sans-serif;font-size:14px">' +
    '<p>Paste this into <b>VFD Scanner › Settings › Connection code</b> on each phone:</p>' +
    '<textarea id="c" style="width:100%;height:120px;font-family:monospace" readonly onclick="this.select()">' + code + '</textarea>' +
    '<p style="color:#666">The link must end with <b>/exec</b>. If it ends with /dev, copy the Web app URL from ' +
    'Deploy › Manage deployments instead and add <b>#' + token_() + '</b> after it.</p>' +
    '<p style="color:#666">Treat this code like a password: anyone who has it can add rows.</p></div>'
  ).setWidth(560).setHeight(320);
  ui.showModalDialog(html, 'VFD Scanner connection code');
}

function resetConnectionCode() {
  var ui = SpreadsheetApp.getUi();
  if (ui.alert('Make a new code?', 'Every phone will need the new code before it can upload again.', ui.ButtonSet.OK_CANCEL) !== ui.Button.OK) return;
  PropertiesService.getScriptProperties().deleteProperty('TOKEN');
  showConnectionCode();
}

// ---------------------------------------------------------------- web app

function doGet() {
  return out_({ ok: true, app: 'VFD Scanner', note: 'Use POST' });
}

function doPost(e) {
  var req;
  try { req = JSON.parse(e.postData.contents); } catch (err) { return out_({ ok: false, error: 'Bad request' }); }
  if (!req || req.token !== token_()) return out_({ ok: false, auth: true, error: 'Wrong connection code' });

  var lock = LockService.getScriptLock();
  if (!lock.tryLock(30000)) return out_({ ok: false, retry: true, error: 'Sheet busy, try again' });
  try {
    return out_(handle_(req));
  } catch (err) {
    return out_({ ok: false, retry: true, error: String(err && err.message || err) });
  } finally {
    lock.releaseLock();
  }
}

function handle_(req) {
  switch (req.action) {
    case 'ping': return { ok: true, sheet: SpreadsheetApp.getActive().getName() };
    case 'serials': return { ok: true, items: allSerials_() };
    case 'upsert': return upsert_(req);
    case 'delete': return remove_(req);
    default: return { ok: false, error: 'Unknown action' };
  }
}

function out_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}

// ---------------------------------------------------------------- sheet access

function norm_(s) { return String(s == null ? '' : s).toUpperCase().replace(/\s+/g, ''); }

function isModelTab_(sh) { return sh.getRange(1, COL.SERIAL).getValue() === HEADERS[1]; }

function modelTabs_() { return SpreadsheetApp.getActive().getSheets().filter(isModelTab_); }

/** Finds a serial number on any model tab. Returns {sheet, row} or null. */
function find_(serial) {
  var key = norm_(serial);
  if (!key) return null;
  var tabs = modelTabs_();
  for (var t = 0; t < tabs.length; t++) {
    var sh = tabs[t], n = sh.getLastRow() - 1;
    if (n < 1) continue;
    var vals = sh.getRange(2, COL.SERIAL, n, 1).getValues();
    for (var i = 0; i < n; i++) if (norm_(vals[i][0]) === key) return { sheet: sh, row: i + 2 };
  }
  return null;
}

function same_(a, b) { return a && b && a.sheet.getSheetId() === b.sheet.getSheetId() && a.row === b.row; }

function info_(hit) {
  var v = hit.sheet.getRange(hit.row, 1, 1, HEADERS.length).getValues()[0];
  var rt = hit.sheet.getRange(hit.row, COL.PHOTO).getRichTextValue();
  return {
    serial: String(v[COL.SERIAL - 1]), model: String(v[COL.MODEL - 1]), code: String(v[COL.CODE - 1]),
    date: v[COL.DATE - 1] instanceof Date ? v[COL.DATE - 1].getTime() : null,
    by: String(v[COL.BY - 1]), city: String(v[COL.CITY - 1]), photoUrl: (rt && rt.getLinkUrl()) || null,
    tab: hit.sheet.getName()
  };
}

function allSerials_() {
  var items = [];
  modelTabs_().forEach(function (sh) {
    var n = sh.getLastRow() - 1;
    if (n < 1) return;
    sh.getRange(2, 1, n, COL.CITY).getValues().forEach(function (v) {
      if (v[COL.SERIAL - 1] !== '') items.push([String(v[COL.SERIAL - 1]), String(v[COL.MODEL - 1]), String(v[COL.BY - 1]), String(v[COL.CITY - 1])]);
    });
  });
  return items;
}

function tabName_(model) { return String(model).replace(/[\[\]:*?\/\\]/g, '-').slice(0, 99); }

/** The tab for a model, created (with header) if needed. */
function tab_(model) {
  var ss = SpreadsheetApp.getActive();
  var name = tabName_(model);
  var sheets = ss.getSheets();
  for (var i = 0; i < sheets.length; i++) {
    if (sheets[i].getName().toUpperCase() === name.toUpperCase() && isModelTab_(sheets[i])) return sheets[i];
  }
  var sh;
  // Reuse the empty starter tab of a new spreadsheet.
  if (sheets.length === 1 && sheets[0].getLastRow() === 0) { sh = sheets[0]; sh.setName(name); }
  else sh = ss.insertSheet(name);
  var head = sh.getRange(1, 1, 1, HEADERS.length);
  head.setValues([HEADERS])
    .setBackground('#404040').setFontColor('#FFFFFF').setFontWeight('bold').setFontSize(9)
    .setHorizontalAlignment('center').setVerticalAlignment('middle')
    .setBorder(true, true, true, true, true, true, '#FFFFFF', SpreadsheetApp.BorderStyle.SOLID);
  sh.setFrozenRows(1);
  sh.setRowHeight(1, 26);
  for (var c = 0; c < WIDTHS.length; c++) sh.setColumnWidth(c + 1, WIDTHS[c]);
  return sh;
}

/** Writes one row in the Dash table style. */
function writeRow_(sh, row, d) {
  var all = sh.getRange(row, 1, 1, HEADERS.length);
  all.setFontSize(9).setHorizontalAlignment('center').setVerticalAlignment('middle')
    .setBackground('#EDEDED').setFontColor('#000000').setFontWeight('normal')
    .setBorder(true, true, true, true, true, true, '#FFFFFF', SpreadsheetApp.BorderStyle.SOLID);
  sh.getRange(row, COL.MODEL).setBackground('#7F7F7F').setFontColor('#FFFFFF').setFontWeight('bold');
  // Text format first, so serials like 0012… keep their leading zeros.
  sh.getRange(row, COL.SERIAL).setNumberFormat('@');
  sh.getRange(row, COL.CODE).setNumberFormat('@');
  sh.getRange(row, COL.DATE).setNumberFormat('dd/mm/yyyy hh:mm');
  sh.getRange(row, 1, 1, COL.CITY).setValues([[d.model, d.serial, d.code, d.date, d.by, d.city]]);
  var cell = sh.getRange(row, COL.PHOTO);
  if (d.photoUrl) {
    cell.setRichTextValue(SpreadsheetApp.newRichTextValue().setText('Open photo').setLinkUrl(d.photoUrl).build());
    cell.setFontColor('#0563C1');
  } else {
    cell.clearContent();
  }
}

// ---------------------------------------------------------------- photos

function photoRoot_() {
  var props = PropertiesService.getScriptProperties();
  var id = props.getProperty('PHOTO_FOLDER');
  if (id) {
    try { var f = DriveApp.getFolderById(id); if (!f.isTrashed()) return f; } catch (e) { /* recreate */ }
  }
  var parents = DriveApp.getFileById(SpreadsheetApp.getActive().getId()).getParents();
  var base = parents.hasNext() ? parents.next() : DriveApp.getRootFolder();
  var existing = base.getFoldersByName(PHOTO_FOLDER_NAME);
  var root = existing.hasNext() ? existing.next() : base.createFolder(PHOTO_FOLDER_NAME);
  props.setProperty('PHOTO_FOLDER', root.getId());
  return root;
}

function savePhoto_(model, serial, base64) {
  var root = photoRoot_();
  var name = tabName_(model);
  var it = root.getFoldersByName(name);
  var folder = it.hasNext() ? it.next() : root.createFolder(name);
  var blob = Utilities.newBlob(Utilities.base64Decode(base64), 'image/jpeg', serial + '.jpg');
  return folder.createFile(blob).getUrl();
}

function trashPhoto_(url) {
  var m = /\/d\/([\w-]+)/.exec(url || '') || /[?&]id=([\w-]+)/.exec(url || '');
  if (!m) return;
  try { DriveApp.getFileById(m[1]).setTrashed(true); } catch (e) { /* already gone */ }
}

// ---------------------------------------------------------------- actions

/**
 * Add or change one entry.
 * req: {serial, oldSerial?, model, sheet?, code, date (ms), by, city, photo? (base64 JPEG), force?}
 *  - sheet: the tab (device family) to put it on; defaults to the model
 *  - oldSerial: the serial this phone last uploaded for this entry (it is updating its own row)
 *  - force: replace an existing row with the same serial (the user chose "Replace")
 */
function upsert_(req) {
  var serial = norm_(req.serial);
  var model = String(req.model || '').trim();
  var sheetName = String(req.sheet || '').trim() || model;
  if (!serial || !model) return { ok: false, error: 'Serial number and model are required' };

  var own = req.oldSerial ? find_(req.oldSerial) : null;
  var clash = find_(serial);
  if (clash && !same_(clash, own) && !req.force) return { ok: false, conflict: info_(clash) };

  var ownInfo = own ? info_(own) : null;
  var clashInfo = clash && !same_(clash, own) ? info_(clash) : null;

  var photoUrl = null;
  if (req.photo) photoUrl = savePhoto_(sheetName, serial, req.photo);
  else photoUrl = (ownInfo && ownInfo.photoUrl) || (clashInfo && clashInfo.photoUrl) || null;
  [ownInfo, clashInfo].forEach(function (x) { if (x && x.photoUrl && x.photoUrl !== photoUrl) trashPhoto_(x.photoUrl); });

  var data = {
    model: model, serial: serial, code: String(req.code || '').trim(),
    date: new Date(Number(req.date) || Date.now()), by: String(req.by || '').trim(),
    city: CITIES.indexOf(req.city) >= 0 ? req.city : String(req.city || '').trim(), photoUrl: photoUrl
  };

  // Rows that held this entry before. If exactly one and it is already on the right tab: update in place.
  var old = [own, clash && !same_(clash, own) ? clash : null].filter(Boolean);
  var target = tab_(sheetName);
  if (old.length === 1 && old[0].sheet.getSheetId() === target.getSheetId()) {
    writeRow_(target, old[0].row, data);
    return { ok: true, status: clashInfo ? 'replaced' : (own ? 'updated' : 'added') };
  }
  // Otherwise delete the old rows (bottom-up so indexes stay valid) and append on the model's tab.
  old.sort(function (a, b) { return b.row - a.row; }).forEach(function (h) { h.sheet.deleteRow(h.row); });
  writeRow_(target, target.getLastRow() + 1, data);
  return { ok: true, status: clashInfo ? 'replaced' : (own ? 'updated' : 'added') };
}

/** req: {serial} — removes the row and trashes its photo. */
function remove_(req) {
  var hit = find_(req.serial);
  if (!hit) return { ok: true, status: 'not-found' };
  var i = info_(hit);
  if (i.photoUrl) trashPhoto_(i.photoUrl);
  hit.sheet.deleteRow(hit.row);
  return { ok: true, status: 'deleted' };
}
