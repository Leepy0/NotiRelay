// Code.gs를 가짜 시트·가짜 API로 돌려 보는 시험. 실행: node --test ledger/Code.test.mjs
// 이름은 모두 지어낸 것이다 (공개 레포에 실제 내역을 넣지 않는다)
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const source = fs.readFileSync(new URL('./Code.gs', import.meta.url), 'utf8');
const HEAD = ['날짜', '시각', '가맹점/상품', '금액', '분류', '출처', '결제수단', '주문번호', '비고', '합계 반영', '판매처',
  '상품 금액(할인 전)', '원본 키', '종류'];
let seq = 0;
const line = (name, category, { include = '포함', seller = '', kind = '승인', amount = 1000 } = {}) =>
  ['2026-12-01', '10:00', name, amount, category, '', '', '', '비밀 비고', include, seller, '', 'k' + (++seq), kind];

class Sheet {
  constructor(name, cells) { this.name = name; this.cells = cells; }
  getName() { return this.name; }
  getLastRow() { let n = this.cells.length; while (n && !this.cells[n - 1].some((c) => c !== '')) n--; return n; }
  getLastColumn() { return Math.max(...this.cells.map((r) => r.length)); }
  getMaxRows() { return this.cells.length; }
  insertRowsAfter(at, n) { this.cells.splice(at, 0, ...Array.from({ length: n }, () => [])); }
  insertRowAfter(at) { this.insertRowsAfter(at, 1); }
  deleteRows(at, n) { this.cells.splice(at - 1, n); }
  clearContents() { this.cells = this.cells.map(() => []); }
  setFrozenRows() {}
  setColumnWidth() { return this; }
  getDataRange() { return this.getRange(1, 1, this.cells.length, this.getLastColumn()); }
  getRange(row, col, h = 1, w = 1) {
    const sheet = this;
    const range = {
      getSheet: () => sheet, getRow: () => row, getLastRow: () => row + h - 1, getColumn: () => col, getLastColumn: () => col + w - 1,
      getValues: () => Array.from({ length: h }, (_, i) => Array.from({ length: w }, (_, j) => sheet.cells[row - 1 + i]?.[col - 1 + j] ?? '')),
      getValue: () => range.getValues()[0][0],
      setValues: (v) => {
        assert.equal(v.length, h); v.forEach((r) => assert.equal(r.length, w));
        v.forEach((r, i) => r.forEach((c, j) => { (sheet.cells[row - 1 + i] ??= [])[col - 1 + j] = c; }));
        return range;
      },
      setValue: (v) => range.setValues([[v]]),
      setNumberFormat: () => range, setFontWeight: () => range, setDataValidation: () => range,
    };
    return range;
  }
}

/** respond(이름 목록, 호출 번호), search(이름, 요청) → {code, body} */
function load(months, respond, search = () => found('미분류', '낮음'), key = 'sk-ant-test') {
  const searches = [];
  const sheets = Object.entries(months).map(([n, rows]) => new Sheet(n, [HEAD, ...rows]));
  const requests = [];
  const alerts = [];
  const book = {
    getSheets: () => sheets, getNumSheets: () => sheets.length,
    getSheetByName: (n) => sheets.find((s) => s.name === n) ?? null,
    insertSheet: (n) => { const s = new Sheet(n, [[]]); sheets.push(s); return s; },
  };
  const rule = { requireValueInList: () => rule, build: () => rule };
  const ctx = vm.createContext({
    SpreadsheetApp: { getActive: () => book, getUi: () => ({ alert: (t) => alerts.push(t) }), newDataValidation: () => rule },
    LockService: { getDocumentLock: () => ({ tryLock: () => true, releaseLock() {} }) },
    PropertiesService: { getScriptProperties: () => ({ getProperty: () => key }) },
    Utilities: { formatDate: () => '2026-12-22', sleep() {} },
    UrlFetchApp: {
      fetch(url, options) {
        const req = JSON.parse(options.payload);
        const input = JSON.parse(req.messages[0].content);
        if (req.tools) searches.push(req);
        else requests.push({ url, options, req });
        const r = req.tools ? search(input.이름, req) : respond(input, requests.length);
        return { getResponseCode: () => r.code ?? 200, getContentText: () => (typeof r.body === 'string' ? r.body : JSON.stringify(r.body)) };
      },
    },
  });
  vm.runInContext(source, ctx);
  const cell = (sheet, name) => book.getSheetByName(sheet).cells.find((r) => r[2] === name)?.[4];
  const rules = () => Object.fromEntries((book.getSheetByName('분류표')?.cells.slice(1) ?? []).filter((r) => r[0]).map((r) => [r[0], r.slice(1, 5)]));
  const edit = (sheet, row, col, value) => {
    const range = book.getSheetByName(sheet).getRange(row, col);
    range.setValue(value);
    ctx.onEdit({ range });
  };
  return { ctx, book, requests, searches, alerts, cell, rules, edit };
}

const ok = (results, stop = 'end_turn') => ({
  body: { stop_reason: stop, content: [{ type: 'thinking', thinking: '' }, { type: 'text', text: JSON.stringify({ results }) }] },
});
const URL1 = 'https://example.com/shop';
const result = { type: 'web_search_tool_result', content: [{ type: 'web_search_result', url: URL1, title: '가게' }] };
const found = (category, confidence, { url = URL1, blocks = [result], stop = 'end_turn' } = {}) => {
  const json = JSON.stringify({ category, confidence, business: '업종', url });
  // 실제 응답처럼 글을 여러 조각으로 나눈다
  return { body: { stop_reason: stop, content: [{ type: 'text', text: '찾아볼게요 {' }, ...blocks,
    { type: 'text', text: '결과는 ' + json.slice(0, 12) }, { type: 'text', text: json.slice(12) }] } };
};
const never = () => assert.fail('API를 부르면 안 됨');

test('이름 정리: 법인 표기, 공백, 잘린 괄호, 품목 수량', () => {
  const { ctx } = load({}, never);
  assert.equal(ctx.ruleKey('(주)가나다 마트', '가맹점'), ctx.ruleKey('㈜ 가나다마트', '가맹점'));
  assert.equal(ctx.cleanName('라마바에스(', '가맹점'), '라마바에스');
  assert.equal(ctx.cleanName('사과즙, 100ml, 20개, 2팩', '품목'), '사과즙, 100ml');
  assert.equal(ctx.cleanName('가게, 2개', '가맹점'), '가게, 2개');
});

test('분류표 만들기: 기존 분류로 채우고 같은 이름의 미분류에만 적용한다', () => {
  const t = load({
    '2026-11': [line('(주)하나식당', '외식·배달'), line('둘상회', '식료품'), line('둘상회', '식료품'), line('둘상회', '생활용품')],
    '2026-12': [line('하나식당', '미분류'), line('둘상회', '미분류'), line('셋학원', '고정비'), line('넷가게', '미분류')],
  }, never);
  t.ctx.menuSetup();
  assert.deepEqual(t.rules(), {
    하나식당: ['가맹점', '외식·배달', '기존', '높음'], 둘상회: ['가맹점', '식료품', '기존', '낮음'], 셋학원: ['가맹점', '고정비', '기존', '높음'],
  });
  assert.equal(t.cell('2026-12', '하나식당'), '외식·배달');
  assert.equal(t.cell('2026-12', '둘상회'), '미분류'); // 분류가 엇갈린 이름은 쓰지 않는다
  const before = JSON.stringify(t.rules());
  t.ctx.menuSetup(); // 다시 눌러도 늘지 않는다
  assert.equal(JSON.stringify(t.rules()), before);
});

test('매일 실행: 모르는 이름만 한 번 묻고, 확신이 높은 것만 쓰고, 다음에는 다시 묻지 않는다', () => {
  const t = load({
    '2026-12': [
      line('하나식당', '외식·배달'), line('새카페', '미분류'), line('새카페', '미분류'), line('애매상사', '미분류'),
      line('아기과자, 30g, 2개', '미분류', { seller: '쇼핑몰', kind: '주문 기록' }),
      line('네이버페이', '미분류'), line('토스페이_TOSS', '미분류'),
      line('김아무개', '미분류', { kind: '출금' }), line('모름알림', '미분류', { kind: '알 수 없음' }), line('뺀줄', '미분류', { include: '제외' }),
    ],
  }, (names) => ok(names.map((n) => ({
    id: n.id, category: n.이름 === '새카페' ? '외식·배달' : n.구분 === '품목' ? '육아' : '쇼핑·기타', confidence: n.이름 === '애매상사' ? '낮음' : '높음',
  }))));
  t.ctx.menuSetup();
  t.ctx.runDaily();
  assert.equal(t.requests.length, 1);
  assert.deepEqual(JSON.parse(t.requests[0].req.messages[0].content), [
    { id: 0, 구분: '가맹점', 이름: '새카페' }, { id: 1, 구분: '가맹점', 이름: '애매상사' }, { id: 2, 구분: '품목', 이름: '아기과자, 30g' },
  ]);
  assert.ok(!t.requests[0].options.payload.includes('비밀 비고'));
  assert.ok(!t.requests[0].req.output_config.format.schema.properties.results.items.properties.category.enum.includes('고정비'));
  assert.ok(t.requests[0].req.output_config.format.schema.properties.results.items.properties.category.enum.includes('여행'));
  assert.ok(t.requests[0].req.output_config.format.schema.properties.results.items.properties.category.enum.includes('취미·여가'));
  const month = t.book.getSheetByName('2026-12').cells;
  assert.deepEqual(month.slice(1).map((r) => r[4]),
    ['외식·배달', '외식·배달', '외식·배달', '미분류', '육아', '미분류', '미분류', '미분류', '미분류', '미분류']);
  t.ctx.runDaily();
  assert.equal(t.requests.length, 1);
  assert.deepEqual(t.book.getSheetByName('분류 기록').cells[2].slice(1), [0, 3, 3, 5, '']);
});

test('API 실패: 미분류로 두고 다음 실행에서 다시 묻는다', () => {
  let mode = 'down';
  const t = load({ '2026-12': [line('새카페', '미분류')] }, (names) =>
    mode === 'down' ? { code: 529, body: 'overloaded' } : mode === 'refusal' ? ok([], 'refusal')
      : ok(names.map((n) => ({ id: n.id, category: '외식·배달', confidence: '높음' }))));
  t.ctx.menuSetup();
  t.ctx.runDaily();
  assert.equal(t.requests.length, 3); // 두 번 더 시도
  mode = 'refusal';
  t.ctx.runDaily();
  assert.equal(t.cell('2026-12', '새카페'), '미분류');
  assert.deepEqual(t.rules(), {});
  mode = 'up';
  t.ctx.runDaily();
  assert.equal(t.cell('2026-12', '새카페'), '외식·배달');
});

test('key 오류는 다시 시도하지 않고 다음 묶음도 보내지 않는다', () => {
  const rows = Array.from({ length: 45 }, (_, i) => line('가게' + i + '호', '미분류'));
  const t = load({ '2026-12': rows }, () => ({ code: 401, body: { error: { message: 'invalid x-api-key' } } }));
  t.ctx.menuSetup();
  const r = t.ctx.classify(true);
  assert.equal(t.requests.length, 1);
  assert.match(r.errors.join(), /401 invalid x-api-key/);
});

test('20개씩 묶고, 빠지거나 이상한 id는 무시한다', () => {
  const rows = Array.from({ length: 45 }, (_, i) => line('가게' + i + '호', '미분류'));
  const t = load({ '2026-12': rows }, (names) => ok([
    ...names.slice(1).map((n) => ({ id: n.id, category: '식료품', confidence: '높음' })), { id: 99, category: '식료품', confidence: '높음' },
  ]));
  t.ctx.menuSetup();
  const r = t.ctx.classify(true);
  assert.deepEqual(t.requests.map((q) => JSON.parse(q.req.messages[0].content).length), [20, 20, 5]);
  assert.equal(r.filled.api, 42);
  assert.equal(r.left, 3);
});

test('직접 고친 분류를 배우고, API 결과보다 우선한다', () => {
  const t = load({ '2026-12': [line('새카페', '미분류'), line('새카페', '미분류'), line('네이버페이', '미분류')] },
    (names) => ok(names.map((n) => ({ id: n.id, category: '쇼핑·기타', confidence: '낮음' }))));
  t.ctx.menuSetup();
  t.ctx.runDaily();
  assert.deepEqual(t.rules()['새카페'], ['가맹점', '쇼핑·기타', 'API', '낮음']);
  t.edit('2026-12', 2, 5, '외식·배달');
  assert.deepEqual(t.rules()['새카페'], ['가맹점', '외식·배달', '사용자', '높음']);
  t.edit('2026-12', 4, 5, '쇼핑·기타'); // 결제 통로 이름은 규칙으로 남기지 않는다
  assert.equal(t.rules()['네이버페이'], undefined);
  t.ctx.runDaily();
  assert.equal(t.book.getSheetByName('2026-12').cells[2][4], '외식·배달');
  assert.equal(t.requests.length, 1);
});

test('분류표를 직접 고치면 사용자가 정한 것이 된다', () => {
  const t = load({ '2026-12': [line('새카페', '미분류')] }, (names) => ok(names.map((n) => ({ id: n.id, category: '외식·배달', confidence: '낮음' }))));
  t.ctx.menuSetup();
  t.ctx.runDaily();
  t.edit('분류표', 2, 5, '높음');
  assert.deepEqual(t.rules()['새카페'], ['가맹점', '외식·배달', '사용자', '높음']);
  t.ctx.runDaily();
  assert.equal(t.cell('2026-12', '새카페'), '외식·배달');
});

test('API 시험은 달 탭과 분류표를 바꾸지 않는다', () => {
  const t = load({ '2026-12': [line('하나식당', '외식·배달'), line('둘상회', '식료품'), line('새카페', '미분류')] },
    (names) => ok(names.map((n) => ({ id: n.id, category: '식료품', confidence: '높음' }))));
  t.ctx.menuSetup();
  const before = JSON.stringify([t.book.getSheetByName('2026-12').cells, t.rules()]);
  t.ctx.menuTest();
  assert.equal(JSON.stringify([t.book.getSheetByName('2026-12').cells, t.rules()]), before);
  assert.match(t.alerts.at(-1), /전체 일치율: 50% \(1\/2\)/);
  assert.equal(t.book.getSheetByName('API 시험').cells[1][0], '하나식당');
});

test('글자로 저장된 금액을 알리고, 머리글이 다른 탭은 건드리지 않는다', () => {
  const t = load({ '2026-12': [line('하나식당', '외식·배달', { amount: '17,000원' })], '2026-10': [line('하나식당', '미분류')] }, never);
  t.book.getSheetByName('2026-10').cells[0] = HEAD.map((h) => (h === '분류' ? '범주' : h));
  t.ctx.menuSetup();
  assert.match(t.alerts.at(-1), /숫자가 아닌 줄 1개/);
  assert.equal(t.cell('2026-10', '하나식당'), '미분류');
});

const unsure = (names) => ok(names.map((n) => ({ id: n.id, category: '미분류', confidence: '낮음' })));

test('웹 검색: 이름만으로 모르는 가맹점만 한 번 찾고, 확실한 것만 쓴다', () => {
  const answers = {
    숲카페: found('외식·배달', '높음'), 여러곳: found('식료품', '낮음'), 근거없음: found('식료품', '높음', { url: 'https://example.com/other' }),
    결과없음: found('식료품', '높음', { blocks: [{ type: 'web_search_tool_result', content: [] }] }),
  };
  const t = load({ '2026-12': [...Object.keys(answers).map((n) => line(n, '미분류')), line('모를물건', '미분류', { seller: '쇼핑몰' }), line('NHN KCP', '미분류')] },
    unsure, (name) => answers[name]);
  t.ctx.menuSetup();
  t.ctx.runDaily();
  assert.deepEqual(t.searches.map((q) => JSON.parse(q.messages[0].content)), Object.keys(answers).map((n) => ({ 이름: n })));
  assert.equal(t.cell('2026-12', '숲카페'), '외식·배달');
  for (const n of ['여러곳', '근거없음', '결과없음', '모를물건', 'NHN KCP']) assert.equal(t.cell('2026-12', n), '미분류');
  assert.deepEqual(t.rules()['숲카페'], ['가맹점', '외식·배달', 'API', '높음']);
  assert.equal(t.book.getSheetByName('분류표').cells[1][6], '검색: 업종 ' + URL1);
  assert.equal(t.book.getSheetByName('분류 기록').cells[1][2], 1);
  t.ctx.runDaily();
  assert.equal(t.searches.length, 4);
});

test('웹 검색: 실패하면 다음에 다시 찾고, 멈춘 응답은 이어서 한다', () => {
  const broken = { type: 'web_search_tool_result', content: { type: 'web_search_tool_result_error', error_code: 'unavailable' } };
  let mode = 'off';
  const t = load({ '2026-12': [line('숲카페', '미분류'), line('들카페', '미분류')] }, unsure, (name, req) =>
    mode === 'off' ? { code: 400, body: { error: { message: 'web search is not enabled' } } }
      : mode === 'broken' ? found('외식·배달', '높음', { blocks: [broken] })
        : req.messages.length === 1 ? { body: { stop_reason: 'pause_turn', content: [result] } } : found('외식·배달', '높음', { blocks: [] }));
  t.ctx.menuSetup();
  assert.match(t.ctx.classify(true).errors.join(), /not enabled/);
  assert.equal(t.searches.length, 1); // 설정 오류면 바로 멈춘다
  mode = 'broken';
  assert.match(t.ctx.classify(true).errors.join(), /unavailable/);
  assert.equal(t.cell('2026-12', '숲카페'), '미분류');
  mode = 'pause';
  assert.equal(t.ctx.classify(true).filled.api, 2);
  assert.equal(t.requests.length, 1);
});
