/**
 * 自動視聴タイマー用：スプレッドシートの「自動視聴」シートを読み書きするWebアプリ
 * ※既存のスクリプトとぶつからないよう、新しい単独のApps Scriptプロジェクト（script.google.com）に貼って使う
 * 1行目は見出し。A=URL / B=目標視聴回数 / C=現状の視聴回数 / D=最後に開いた日 / E=視聴回数の更新日時 / F=タイトル（自動）
 */
const SPREADSHEET_ID = '1y4F3qjnNVk3sIoQjb4qOduja5Mn2TGAWVmpLH1UdIz0';
const SHEET_NAME = '自動視聴';
const SORT_DESC = true;   // 目標視聴回数の多い順（false で少ない順）
const TOKEN = 'ここに合言葉を入れる';   // アプリの「合言葉」と同じ文字にする

function doGet(e) {
  const p = e.parameter || {};
  if (p.token !== TOKEN) return avJson({ ok: false, error: '合言葉が違います' });
  const sh = SpreadsheetApp.openById(SPREADSHEET_ID).getSheetByName(SHEET_NAME);
  if (!sh) return avJson({ ok: false, error: 'シート「' + SHEET_NAME + '」がありません' });
  const tz = 'Asia/Tokyo';
  const today = Utilities.formatDate(new Date(), tz, 'yyyy-MM-dd');
  const fmtDay = v => v instanceof Date ? Utilities.formatDate(v, tz, 'yyyy-MM-dd') : String(v || '').trim();

  if (p.action === 'opened' || p.action === 'count') {
    const row = avFindRow(sh, Number(p.row), String(p.url || ''));
    if (!row) return avJson({ ok: false, error: 'URLの行が見つかりません' });
    if (p.action === 'opened') {
      sh.getRange(row, 4).setNumberFormat('@').setValue(today);
    } else {
      sh.getRange(row, 3).setValue(Number(p.count));
      sh.getRange(row, 5).setValue(Utilities.formatDate(new Date(), tz, 'yyyy-MM-dd HH:mm'));
      // タイトルは初回だけ（空欄のときに）書き込む
      if (p.title && !String(sh.getRange(row, 6).getValue()).trim()) sh.getRange(row, 6).setValue(p.title);
    }
    return avJson({ ok: true, row: row });
  }

  const last = sh.getLastRow();
  const rows = [];
  if (last >= 2) {
    sh.getRange(2, 1, last - 1, 4).getValues().forEach((r, i) => {
      const url = String(r[0] || '').trim();
      if (!url) return;
      rows.push({ row: i + 2, url: url, target: Number(r[1]) || 0, current: Number(r[2]) || 0, lastOpened: fmtDay(r[3]) });
    });
  }
  return avJson({ ok: true, today: today, rows: rows });
}

/** 行番号のURLが変わっていたら、URLで探し直す（行の並べ替え対策） */
function avFindRow(sh, row, url) {
  if (row >= 2 && String(sh.getRange(row, 1).getValue()).trim() === url) return row;
  const last = sh.getLastRow();
  if (last < 2) return 0;
  const urls = sh.getRange(2, 1, last - 1, 1).getValues();
  for (let i = 0; i < urls.length; i++) if (String(urls[i][0]).trim() === url) return i + 2;
  return 0;
}

function avJson(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}

/** 目標視聴回数の順に並べ替える */
function avSort() {
  const sh = SpreadsheetApp.openById(SPREADSHEET_ID).getSheetByName(SHEET_NAME);
  const last = sh.getLastRow();
  if (last > 2) sh.getRange(2, 1, last - 1, 6).sort({ column: 2, ascending: !SORT_DESC });
}

/** シートを編集したら並べ替え（URLと目標の両方が入った行だけ。入力途中で行が動かないように） */
function avOnEdit(e) {
  const r = e && e.range;
  if (!r || r.getSheet().getName() !== SHEET_NAME || r.getRow() < 2) return;
  const v = r.getSheet().getRange(r.getRow(), 1, 1, 2).getValues()[0];
  if (String(v[0]).trim() && v[1] !== '') avSort();
}

/** 最初に1回だけ実行：編集時の自動並べ替えを有効にする */
function setupTrigger() {
  ScriptApp.getProjectTriggers().filter(t => t.getHandlerFunction() === 'avOnEdit').forEach(t => ScriptApp.deleteTrigger(t));
  ScriptApp.newTrigger('avOnEdit').forSpreadsheet(SPREADSHEET_ID).onEdit().create();
  avSort();
}
