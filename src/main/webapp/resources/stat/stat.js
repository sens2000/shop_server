/* SHOP2026 본사 통계 공통 (화면마다 St.* 를 씀).  CTX · CSRF · SHOPS · WHO 는 top.jspf 가 넣음 */
var St = (function () {
  "use strict";
  var S = {};
  function esc(s) { return String(s == null ? "" : s).replace(/[&<>"']/g, function (c) { return {"&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"}[c]; }); }
  S.esc = esc;
  S.$ = function (id) { return document.getElementById(id); };
  S.num = function (v) { var n = Number(v); return isNaN(n) ? 0 : n; };
  S.won = function (v) { if (v === null || v === undefined || v === "") return ""; var n = Math.round(S.num(v)); return n.toLocaleString("ko-KR"); };
  /** 1억 2,845만 · 488만 · 9,800 */
  S.short = function (v) {
    var n = Math.round(S.num(v)), a = Math.abs(n), s = n < 0 ? "-" : "";
    if (a >= 100000000) { var e = Math.floor(a / 100000000), m = Math.round((a % 100000000) / 10000); return s + e + "억" + (m ? " " + m.toLocaleString("ko-KR") + "만" : ""); }
    if (a >= 100000) return s + Math.round(a / 10000).toLocaleString("ko-KR") + "만";
    return s + a.toLocaleString("ko-KR");
  };
  S.pct = function (a, b, d) { b = S.num(b); if (!b) return "-"; return (S.num(a) * 100 / b).toFixed(d == null ? 1 : d) + "%"; };
  S.mobile = function () { return window.matchMedia("(max-width:800px)").matches; };
  S.money = function (v) { return S.mobile() ? S.short(v) : S.won(v); };

  // ---------------------------------------------------------------- 서버
  S.get = function (url, p) {
    var q = [];
    for (var k in p) if (p[k] !== undefined && p[k] !== null && p[k] !== "") q.push(encodeURIComponent(k) + "=" + encodeURIComponent(p[k]));
    return fetch(CTX + url + (q.length ? "?" + q.join("&") : ""), {credentials: "same-origin"}).then(res);
  };
  S.post = function (url, p) {
    var b = new URLSearchParams();
    for (var k in p) if (p[k] !== undefined && p[k] !== null) b.append(k, p[k]);
    return fetch(CTX + url, {method: "POST", credentials: "same-origin", headers: {"X-CSRF": CSRF}, body: b}).then(res);
  };
  function res(r) {
    if (r.status === 401) { location.href = CTX + "/stat/login"; throw new Error("login"); }
    return r.json().then(function (j) { if (!j.ok) { var e = new Error(j.err || "오류"); e.user = true; throw e; } return j; });
  }
  S.fail = function (el) {
    return function (e) {
      if (e && e.message === "login") return;
      var m = e && e.user ? e.message : "서버에 연결하지 못했습니다. 잠시 뒤 다시 해 주세요.";
      if (el) el.innerHTML = '<div class="err">' + esc(m) + '</div>'; else S.toast(m);
    };
  };
  S.toast = function (m, ms) {
    var t = document.createElement("div"); t.className = "toast"; t.textContent = m; document.body.appendChild(t);
    setTimeout(function () { t.remove(); }, ms || 3200);
  };
  S.busy = function (el, on) { if (el) el.classList.toggle("spin", !!on); };

  // ---------------------------------------------------------------- 조건 (기간 · 매장)
  var qs = new URLSearchParams(location.search);
  function ymd(d) { return d.getFullYear() + "-" + ("0" + (d.getMonth() + 1)).slice(-2) + "-" + ("0" + d.getDate()).slice(-2); }
  S.ymd = ymd;
  S.f = {from: qs.get("from") || "", to: qs.get("to") || "", shop: qs.get("shop") || safeGet("st_shop") || "", biz: qs.get("biz") || ""};
  function safeGet(k) { try { return localStorage.getItem(k) || ""; } catch (e) { return ""; } }
  function safeSet(k, v) { try { localStorage.setItem(k, v); } catch (e) { } }
  if (S.f.shop && !SHOPS.some(function (s) { return s.no === S.f.shop; })) S.f.shop = "";
  if (SHOPS.length === 1) S.f.shop = SHOPS[0].no;
  (function () { var t = new Date(); if (!S.f.to) S.f.to = ymd(t); if (!S.f.from) S.f.from = ymd(new Date(t.getFullYear(), t.getMonth(), 1)); })();
  S.shopOpts = function (sel, all) {
    var h = all === false ? "" : '<option value="">' + (SHOPS.length > 1 ? "전체 매장 (" + SHOPS.length + "곳)" : "내 매장") + "</option>";
    if (SHOPS.length === 1 && all !== false) h = "";
    SHOPS.forEach(function (s) { h += '<option value="' + esc(s.no) + '"' + (s.no === sel ? " selected" : "") + ">" + esc(s.nm || s.no) + "</option>"; });
    return h;
  };
  /** 조건 줄 : o = {period:true, shop:true, extra:html, onGo:fn} */
  S.filters = function (o) {
    var el = S.$("filters"), h = "";
    if (o.period !== false) {
      h += '<label class="fl">기간<span style="display:flex;gap:6px;align-items:center"><input type="date" class="in" id="f_from" value="' + S.f.from + '"> ~ <input type="date" class="in" id="f_to" value="' + S.f.to + '"></span></label>' +
        '<div style="display:flex;gap:6px;flex-wrap:wrap"><button type="button" class="btn" data-p="today">오늘</button><button type="button" class="btn" data-p="month">이번 달</button>' +
        '<button type="button" class="btn" data-p="last">지난 달</button><button type="button" class="btn" data-p="y">올해</button></div>';
    }
    if (o.shop !== false && SHOPS.length > 1) {
      h += '<label class="fl fshop">매장<select class="in" id="f_shop" style="min-width:180px">' + S.shopOpts(S.f.shop) + "</select></label>";
      h += '<label class="fl">업종<select class="in" id="f_biz"><option value="">전체 업종</option>' +
        [["COS", "화장품"], ["APP", "의류"], ["NAIL", "네일"], ["HAIR", "미용"]].map(function (b) { return '<option value="' + b[0] + '"' + (S.f.biz === b[0] ? " selected" : "") + ">" + b[1] + "</option>"; }).join("") +
        "</select></label>";
    }
    h += o.extra || "";
    h += '<div style="display:flex;gap:8px" class="grow"><button type="button" class="btn pri" id="f_go">조회</button>' + (o.excel === false ? "" : '<button type="button" class="btn" id="f_xls">엑셀 받기</button>') + "</div>";
    el.innerHTML = h;
    el.querySelectorAll("[data-p]").forEach(function (b) {
      b.onclick = function () {
        var t = new Date(), p = b.getAttribute("data-p"), f, e = t;
        if (p === "today") f = t;
        else if (p === "month") f = new Date(t.getFullYear(), t.getMonth(), 1);
        else if (p === "last") { f = new Date(t.getFullYear(), t.getMonth() - 1, 1); e = new Date(t.getFullYear(), t.getMonth(), 0); }
        else f = new Date(t.getFullYear(), 0, 1);
        S.$("f_from").value = ymd(f); S.$("f_to").value = ymd(e); go();
      };
    });
    function go() {
      if (S.$("f_from")) { S.f.from = S.$("f_from").value; S.f.to = S.$("f_to").value; }
      var sh = S.$("f_shop") || S.$("m_shop");
      if (sh) { S.f.shop = sh.value; safeSet("st_shop", S.f.shop); }
      if (S.$("f_biz")) S.f.biz = S.$("f_biz").value;
      var u = new URLSearchParams(location.search);
      ["from", "to", "shop", "biz"].forEach(function (k) { if (S.f[k]) u.set(k, S.f[k]); else u.delete(k); });
      history.replaceState(null, "", location.pathname + "?" + u.toString());
      mark();
      o.onGo();
    }
    function mark() {
      el.querySelectorAll("[data-p]").forEach(function (b) { b.classList.remove("on"); });
      var t = new Date(), m1 = ymd(new Date(t.getFullYear(), t.getMonth(), 1));
      var p = S.f.from === ymd(t) && S.f.to === ymd(t) ? "today" : S.f.from === m1 && S.f.to === ymd(t) ? "month" : "";
      var b = p && el.querySelector('[data-p="' + p + '"]'); if (b) b.classList.add("on");
    }
    S.$("f_go").onclick = go;
    if (S.$("f_xls")) S.$("f_xls").onclick = function () { if (S.lastTable) S.csv(S.lastTable.name, S.lastTable.cols, S.lastTable.rows); else S.toast("받을 표가 없습니다"); };
    var ms = S.$("m_shop");
    if (ms) { ms.innerHTML = S.shopOpts(S.f.shop); ms.onchange = go; }
    var fs = S.$("f_shop"); if (fs) fs.onchange = function () { if (ms) ms.value = fs.value; };
    mark();
    S.go = go;
    return go;
  };

  // ---------------------------------------------------------------- 표
  /** cols = [{t, n}]  n : 0 글자 · 1 숫자(합계) · 2 숫자(합계 안 냄) · 3 % · 'h' 이미 만든 HTML.  o = {name, total, click(row, i, tr), fmt(i, v, row)} */
  S.table = function (el, cols, rows, o) {
    o = o || {};
    if (typeof el === "string") el = S.$(el);
    if (!rows || !rows.length) { el.innerHTML = '<div class="empty">' + (o.empty || "자료가 없습니다") + "</div>"; return; }
    var h = '<div class="tw"><table class="t"><thead><tr>';
    cols.forEach(function (c) { h += '<th class="' + (c.n && c.n !== "h" ? "n" : "") + '">' + esc(c.t) + "</th>"; });
    h += "</tr></thead><tbody>";
    var sum = cols.map(function () { return 0; });
    rows.forEach(function (r, i) {
      h += '<tr data-i="' + i + '"' + (o.click ? ' class="click"' : "") + ">";
      cols.forEach(function (c, k) {
        var v = r[k], t;
        if (o.fmt) { t = o.fmt(k, v, r); if (t !== undefined) { h += '<td class="' + (c.n && c.n !== "h" ? "n" : "") + '">' + t + "</td>"; if (c.n === 1) sum[k] += S.num(v); return; } }
        if (c.n === "h") t = v;
        else if (c.n === 3) t = v == null ? "" : S.num(v).toFixed(2) + "%";
        else if (c.n) { t = S.won(v); if (S.num(v) < 0) t = '<span class="neg">' + t + "</span>"; }
        else t = esc(v);
        if (c.n === 1) sum[k] += S.num(v);
        h += '<td class="' + (c.n && c.n !== "h" ? "n" : "") + '">' + t + "</td>";
      });
      h += "</tr>";
    });
    if (o.total !== false && cols.some(function (c) { return c.n === 1; }) && rows.length > 1) {
      h += '<tr class="sum">';
      cols.forEach(function (c, k) { h += '<td class="' + (c.n ? "n" : "") + '">' + (k === 0 ? "합계" : c.n === 1 ? S.won(sum[k]) : "") + "</td>"; });
      h += "</tr>";
    }
    el.innerHTML = h + "</tbody></table></div>";
    if (o.click) el.querySelectorAll("tbody tr[data-i]").forEach(function (tr) {
      tr.onclick = function () { el.querySelectorAll("tr.sel").forEach(function (x) { x.classList.remove("sel"); }); tr.classList.add("sel"); o.click(rows[+tr.getAttribute("data-i")], +tr.getAttribute("data-i"), tr); };
    });
    if (o.name) S.lastTable = {name: o.name, cols: cols, rows: rows};
  };
  /** 엑셀에서 열리는 CSV */
  // 엑셀 받기 : 진짜 .xlsx 를 브라우저에서 만듦 (CSV 는 엑셀 버전에 따라 한글이 깨져서).  이름은 예전과 같이 S.csv
  //   숫자 (number) 는 숫자 칸, 나머지는 글자 칸 (앞 0 유지)
  var CRC = (function () { var t = [], c, n, k; for (n = 0; n < 256; n++) { c = n; for (k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1; t[n] = c >>> 0; } return t; })();
  function crc32(u) { var c = 0xFFFFFFFF; for (var i = 0; i < u.length; i++) c = CRC[(c ^ u[i]) & 255] ^ (c >>> 8); return (c ^ 0xFFFFFFFF) >>> 0; }
  function zip(files) {   // 압축 안 하는 zip (store)
    var enc = new TextEncoder(), parts = [], cen = [], off = 0;
    var u16 = function (v) { return [v & 255, (v >>> 8) & 255]; }, u32 = function (v) { return [v & 255, (v >>> 8) & 255, (v >>> 16) & 255, (v >>> 24) & 255]; };
    files.forEach(function (f) {
      var nm = enc.encode(f[0]), d = enc.encode(f[1]), c = crc32(d);
      var h = [].concat([0x50, 0x4b, 3, 4], u16(20), u16(0x800), u16(0), u16(0), u16(0x21), u32(c), u32(d.length), u32(d.length), u16(nm.length), u16(0));
      parts.push(new Uint8Array(h), nm, d);
      cen.push(new Uint8Array([].concat([0x50, 0x4b, 1, 2], u16(20), u16(20), u16(0x800), u16(0), u16(0), u16(0x21), u32(c), u32(d.length), u32(d.length),
        u16(nm.length), u16(0), u16(0), u16(0), u16(0), u32(0), u32(off))), nm);
      off += h.length + nm.length + d.length;
    });
    var cs = cen.reduce(function (s, x) { return s + x.length; }, 0);
    return new Blob(parts.concat(cen, [new Uint8Array([].concat([0x50, 0x4b, 5, 6], u16(0), u16(0), u16(files.length), u16(files.length), u32(cs), u32(off), u16(0)))]),
      {type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"});
  }
  S.xlsx = function (file, head, rows) {
    var X = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n', M = 'xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"';
    var esc = function (v) { return String(v).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;").replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/g, " "); };
    var col = function (i) { var s = ""; for (i++; i > 0; i = Math.floor((i - 1) / 26)) s = String.fromCharCode(65 + (i - 1) % 26) + s; return s; };
    var row = function (r, n, hd) {
      return '<row r="' + n + '">' + r.map(function (v, i) {
        if (v == null || v === "") return "";
        var ref = col(i) + n;
        if (!hd && typeof v === "number" && isFinite(v)) return '<c r="' + ref + '" s="2"><v>' + v + "</v></c>";
        return '<c r="' + ref + '" t="inlineStr"' + (hd ? ' s="1"' : "") + '><is><t xml:space="preserve">' + esc(v) + "</t></is></c>";
      }).join("") + "</row>";
    };
    var sh = X + "<worksheet " + M + '><sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews><cols>' +
      head.map(function (h, i) { return '<col min="' + (i + 1) + '" max="' + (i + 1) + '" width="15" customWidth="1"/>'; }).join("") + "</cols><sheetData>" +
      row(head, 1, true) + rows.map(function (r, i) { return row(r, i + 2, false); }).join("") + "</sheetData></worksheet>";
    var R = 'http://schemas.openxmlformats.org/officeDocument/2006/relationships', P = 'http://schemas.openxmlformats.org/package/2006/relationships';
    var blob = zip([
      ["[Content_Types].xml", X + '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>' +
        '<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>' +
        '<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>'],
      ["_rels/.rels", X + '<Relationships xmlns="' + P + '"><Relationship Id="rId1" Type="' + R + '/officeDocument" Target="xl/workbook.xml"/></Relationships>'],
      ["xl/workbook.xml", X + "<workbook " + M + ' xmlns:r="' + R + '"><sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets></workbook>'],
      ["xl/_rels/workbook.xml.rels", X + '<Relationships xmlns="' + P + '"><Relationship Id="rId1" Type="' + R + '/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="' + R + '/styles" Target="styles.xml"/></Relationships>'],
      ["xl/styles.xml", X + "<styleSheet " + M + '><fonts count="2"><font><sz val="10"/><name val="Malgun Gothic"/></font><font><b/><sz val="10"/><name val="Malgun Gothic"/></font></fonts>' +
        '<fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FFE2E8F0"/><bgColor indexed="64"/></patternFill></fill></fills>' +
        '<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>' +
        '<cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/><xf numFmtId="3" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs>' +
        '<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>'],
      ["xl/worksheets/sheet1.xml", sh]
    ]);
    var a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = file;
    document.body.appendChild(a); a.click(); setTimeout(function () { URL.revokeObjectURL(a.href); a.remove(); }, 500);
  };
  S.csv = function (name, cols, rows) {
    var strip = function (v) { return typeof v === "number" ? v : String(v == null ? "" : v).replace(/<[^>]*>/g, ""); };
    S.xlsx(name + "_" + S.f.from + "_" + S.f.to + ".xlsx", cols.map(function (c) { return c.t; }), rows.map(function (r) { return r.map(strip); }));
  };

  // ---------------------------------------------------------------- 그래프 (SVG)
  function nice(mx) { if (mx <= 0) return 1; var p = Math.pow(10, Math.floor(Math.log10(mx))), f = mx / p; return (f <= 1 ? 1 : f <= 2 ? 2 : f <= 5 ? 5 : 10) * p; }
  function axisL(mx) { return mx >= 100000000 ? 84 : 46; }   // 억 단위 눈금 글자가 잘리지 않게
  function skip(n, w) { return Math.max(1, Math.ceil(n / Math.max(4, Math.floor(w / 46)))); }
  /** 세로 막대 : series = [{v:[...], c:'#1E5AA8', name}] (여러 개면 나란히) */
  S.bars = function (el, labels, series, o) {
    o = o || {}; if (typeof el === "string") el = S.$(el);
    if (!labels.length) { el.innerHTML = '<div class="empty">자료가 없습니다</div>'; return; }
    var W = Math.max(el.clientWidth || 600, 280), H = o.h || 200, L = 46, B = 22, n = labels.length, k = series.length;
    var mx = nice(Math.max.apply(null, series.map(function (s) { return Math.max.apply(null, s.v.map(S.num).concat([0])); })));
    L = axisL(mx);
    var cw = (W - L) / n, bw = Math.max(3, Math.min(28, cw * 0.7 / k)), sk = skip(n, W - L);
    var h = '<svg class="chart" viewBox="0 0 ' + W + " " + (H + B) + '" role="img" aria-label="' + esc(o.label || "막대 그래프") + '">';
    for (var g = 0; g <= 4; g++) { var y = H - g * (H - 10) / 4; h += '<line x1="' + L + '" x2="' + W + '" y1="' + y + '" y2="' + y + '" stroke="#EEF2F7"/><text x="' + (L - 6) + '" y="' + (y + 4) + '" font-size="11" text-anchor="end" fill="#94A3B8">' + S.short(mx * g / 4) + "</text>"; }
    labels.forEach(function (lb, i) {
      series.forEach(function (s, j) {
        var v = Math.max(0, S.num(s.v[i])), bh = v / mx * (H - 10), x = L + i * cw + (cw - bw * k) / 2 + j * bw;
        h += '<rect x="' + x.toFixed(1) + '" y="' + (H - bh).toFixed(1) + '" width="' + (bw - (k > 1 ? 1 : 0)).toFixed(1) + '" height="' + bh.toFixed(1) + '" rx="3" fill="' + (s.c || "#1E5AA8") + '"><title>' + esc(lb) + " " + esc(s.name || "") + " " + S.won(s.v[i]) + "</title></rect>";
      });
      if (i % sk === 0) h += '<text x="' + (L + i * cw + cw / 2).toFixed(1) + '" y="' + (H + 16) + '" font-size="11" text-anchor="middle" fill="#64748B">' + esc(lb) + "</text>";
    });
    el.innerHTML = h + "</svg>";
  };
  /** 쌓은 막대 : series = [{v:[...], c, name}]  (날마다 구분별로 위로 쌓음) */
  S.stack = function (el, labels, series, o) {
    o = o || {}; if (typeof el === "string") el = S.$(el);
    if (!labels.length) { el.innerHTML = '<div class="empty">자료가 없습니다</div>'; return; }
    var W = Math.max(el.clientWidth || 600, 280), H = o.h || 220, L = 46, B = 22, n = labels.length;
    var tot = labels.map(function (x, i) { return series.reduce(function (a, s) { return a + Math.max(0, S.num(s.v[i])); }, 0); });
    var mx = nice(Math.max.apply(null, tot.concat([0])));
    L = axisL(mx);
    var cw = (W - L) / n, bw = Math.max(3, Math.min(30, cw * 0.7)), sk = skip(n, W - L);
    var h = '<svg class="chart" viewBox="0 0 ' + W + " " + (H + B) + '" role="img" aria-label="' + esc(o.label || "쌓은 막대 그래프") + '">';
    for (var g = 0; g <= 4; g++) { var y = H - g * (H - 10) / 4; h += '<line x1="' + L + '" x2="' + W + '" y1="' + y + '" y2="' + y + '" stroke="#EEF2F7"/><text x="' + (L - 6) + '" y="' + (y + 4) + '" font-size="11" text-anchor="end" fill="#94A3B8">' + S.short(mx * g / 4) + "</text>"; }
    labels.forEach(function (lb, i) {
      var base = H, x = L + i * cw + (cw - bw) / 2, tip = esc(lb) + " 합계 " + S.won(tot[i]);
      series.forEach(function (s) {
        var v = Math.max(0, S.num(s.v[i])), bh = v / mx * (H - 10);
        if (bh <= 0) return;
        h += '<rect x="' + x.toFixed(1) + '" y="' + (base - bh).toFixed(1) + '" width="' + bw.toFixed(1) + '" height="' + bh.toFixed(1) + '" fill="' + s.c + '"><title>' + esc(lb) + " " + esc(s.name) + " " + S.won(v) + " (" + S.pct(v, tot[i]) + ")</title></rect>";
        base -= bh;
      });
      if (i % sk === 0) h += '<text x="' + (L + i * cw + cw / 2).toFixed(1) + '" y="' + (H + 16) + '" font-size="11" text-anchor="middle" fill="#64748B"><title>' + tip + "</title>" + esc(lb) + "</text>";
    });
    el.innerHTML = h + "</svg>";
  };
  /** 매출 구분 색 (보이는 순서대로) */
  S.KCOL = {"화장품 · 제품": "#1E5AA8", "의류": "#7C3AED", "네일 시술": "#DB2777", "미용 시술": "#EA580C", "피부관리 시술": "#0E9F9A",
    "회원권 (피부관리)": "#5EEAD4", "회원권 (네일)": "#F9A8D4", "회원권 (미용)": "#FDBA74"};
  /** 선 그래프 */
  S.line = function (el, labels, series, o) {
    o = o || {}; if (typeof el === "string") el = S.$(el);
    if (!labels.length) { el.innerHTML = '<div class="empty">자료가 없습니다</div>'; return; }
    var W = Math.max(el.clientWidth || 600, 280), H = o.h || 200, L = 46, B = 22, n = labels.length;
    var mx = nice(Math.max.apply(null, series.map(function (s) { return Math.max.apply(null, s.v.map(S.num).concat([0])); })));
    L = axisL(mx);
    var cw = (W - L) / Math.max(1, n), sk = skip(n, W - L);
    var h = '<svg class="chart" viewBox="0 0 ' + W + " " + (H + B) + '" role="img" aria-label="' + esc(o.label || "선 그래프") + '">';
    for (var g = 0; g <= 4; g++) { var y = H - g * (H - 10) / 4; h += '<line x1="' + L + '" x2="' + W + '" y1="' + y + '" y2="' + y + '" stroke="#EEF2F7"/><text x="' + (L - 6) + '" y="' + (y + 4) + '" font-size="11" text-anchor="end" fill="#94A3B8">' + S.short(mx * g / 4) + "</text>"; }
    series.forEach(function (s) {
      var pts = s.v.map(function (v, i) { return (L + i * cw + cw / 2).toFixed(1) + "," + (H - Math.max(0, S.num(v)) / mx * (H - 10)).toFixed(1); });
      h += '<polyline points="' + pts.join(" ") + '" fill="none" stroke="' + (s.c || "#1E5AA8") + '" stroke-width="2.5"' + (s.dash ? ' stroke-dasharray="6 5"' : "") + "/>";
      s.v.forEach(function (v, i) { var p = pts[i].split(","); h += '<circle cx="' + p[0] + '" cy="' + p[1] + '" r="' + (n > 40 ? 0 : 3) + '" fill="' + (s.c || "#1E5AA8") + '"><title>' + esc(labels[i]) + " " + esc(s.name || "") + " " + S.won(v) + "</title></circle>"; });
    });
    labels.forEach(function (lb, i) { if (i % sk === 0) h += '<text x="' + (L + i * cw + cw / 2).toFixed(1) + '" y="' + (H + 16) + '" font-size="11" text-anchor="middle" fill="#64748B">' + esc(lb) + "</text>"; });
    el.innerHTML = h + "</svg>";
  };
  /** 가로 막대 목록 : rows = [[이름, 값, (오른쪽 글자)]] */
  S.hbars = function (el, rows, o) {
    o = o || {}; if (typeof el === "string") el = S.$(el);
    if (!rows.length) { el.innerHTML = '<div class="empty">자료가 없습니다</div>'; return; }
    var mx = Math.max.apply(null, rows.map(function (r) { return S.num(r[1]); }).concat([1]));
    el.innerHTML = '<div class="hb">' + rows.slice(0, o.max || 12).map(function (r) {
      return '<div class="r"><span style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap" title="' + esc(r[0]) + '">' + esc(r[0]) + '</span><span class="bar"><span style="width:' +
        Math.max(0, S.num(r[1]) / mx * 100).toFixed(1) + "%;background:" + (o.c || "#1E5AA8") + '"></span></span><b>' + (r[2] != null ? esc(r[2]) : S.money(r[1])) + "</b></div>";
    }).join("") + "</div>";
  };
  S.legend = function (items) { return '<div class="legend">' + items.map(function (i) { return '<span><i style="background:' + i[0] + '"></i>' + esc(i[1]) + "</span>"; }).join("") + "</div>"; };
  S.kpi = function (l, v, n, cls) { return '<div class="kpi"><span class="l">' + esc(l) + '</span><span class="v ' + (cls || "") + '">' + v + '</span><span class="n">' + (n || "") + "</span></div>"; };
  S.chips = function (el, list, sel, on) {
    if (typeof el === "string") el = S.$(el);
    el.innerHTML = list.map(function (c) { return '<button type="button" class="chip' + (c[0] === sel ? " on" : "") + '" data-v="' + esc(c[0]) + '">' + esc(c[1]) + "</button>"; }).join("");
    el.querySelectorAll(".chip").forEach(function (b) { b.onclick = function () { el.querySelectorAll(".chip").forEach(function (x) { x.classList.remove("on"); }); b.classList.add("on"); on(b.getAttribute("data-v")); }; });
  };
  S.dlg = function (id, on) { S.$(id).classList.toggle("on", on !== false); };
  S.maskHp = function (hp) { var d = String(hp || "").replace(/\D/g, ""); return d.length < 8 ? d : d.slice(0, 3) + "-****-" + d.slice(-4); };

  // ---------------------------------------------------------------- 메뉴 (휴대폰)
  document.addEventListener("DOMContentLoaded", function () {
    var b = S.$("m_menu"), sd = document.querySelector(".side");
    if (b && sd) {
      b.onclick = function (e) { e.stopPropagation(); sd.classList.toggle("open"); };
      document.addEventListener("click", function (e) { if (sd.classList.contains("open") && !sd.contains(e.target)) sd.classList.remove("open"); });
    }
    var t;
    window.addEventListener("resize", function () { clearTimeout(t); t = setTimeout(function () { if (S.redraw) S.redraw(); }, 250); });
  });
  return S;
})();
