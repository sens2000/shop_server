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
  // 조회 중 표시 : 서버에 묻는 동안 (0.25초 넘으면) 화면 위 가운데에 '조회 중…' (저장 · 실행은 '처리 중…'), 마우스는 모래시계
  (function () {
    if (window.__busyPatched || !window.fetch) return;
    window.__busyPatched = true;
    var n = 0, t = null, el = null, of = window.fetch;
    function show(post) {
      if (!el) {
        var st = document.createElement("style");
        st.textContent = "@keyframes busyspin{to{transform:rotate(360deg)}}";
        document.head.appendChild(st);
        el = document.createElement("div");
        el.style.cssText = "position:fixed;top:14px;left:50%;transform:translateX(-50%);z-index:99999;background:#1e293b;color:#fff;" +
          "padding:9px 20px;border-radius:22px;font-size:14px;font-weight:600;box-shadow:0 6px 16px rgba(0,0,0,.25);display:none;align-items:center;gap:10px";
        el.innerHTML = '<span style="width:15px;height:15px;border:2px solid #fff;border-right-color:transparent;border-radius:50%;' +
          'display:inline-block;animation:busyspin .7s linear infinite"></span><span></span>';
        document.body.appendChild(el);
      }
      el.lastChild.textContent = post ? "처리 중…" : "조회 중…";
      el.style.display = "flex";
      document.documentElement.style.cursor = "progress";
    }
    function hide() {
      if (el) el.style.display = "none";
      document.documentElement.style.cursor = "";
    }
    window.fetch = function (u, o) {
      var post = !!(o && o.method && String(o.method).toUpperCase() !== "GET");
      n++;
      if (n === 1) t = setTimeout(function () { show(post); }, 250);
      var done = function () { n--; if (n <= 0) { n = 0; clearTimeout(t); hide(); } };
      return of.apply(this, arguments).then(function (r) { done(); return r; }, function (e) { done(); throw e; });
    };
  })();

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
  S.f = {from: qs.get("from") || "", to: qs.get("to") || "", shop: qs.get("shop") || safeGet("st_shop") || "", biz: ""};   // 업종 조건은 안 씀 (예전 주소의 biz 무시)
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
      // 2026-12-03 업종 고르기 뺌 (매장으로만 고름)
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
  /** cols = [{t, n}]  n : 0 글자 · 1 숫자(합계) · 2 숫자(합계 안 냄) · 3 % · 'h' 이미 만든 HTML.  o = {name, total, click(row, i, tr), fmt(i, v, row), filter (false 면 필터 줄 없음), sumCalc ({칸: function (sum) → 합계 줄 값})}
   *  제목 : 누르면 정렬 (▲ → ▼ → 처음 순서), 끌어다 놓으면 칸 순서 바꿈.  필터 줄 : 글자는 포함, 숫자는 >1000 · <=0 · 100~500 · =0 도 됨 */
  // 표 도구 : 정렬 · 칸 옮기기 · 필터.  줄 (tr) 을 지우고 다시 만들지 않고 옮기기 · 숨기기만 하므로 화면에서 걸어 둔 체크박스 · 버튼은 그대로 동작
  var FLT_ON = {};   // 표 (el.id) 마다 찾기 줄을 켜 두었나
  function tableTools(el, cols, rows, o) {
    var tb = el.querySelector("table.t"), head = tb.tHead.rows[0], body = tb.tBodies[0];
    var trs = [].slice.call(body.querySelectorAll("tr[data-i]")), sumTr = body.querySelector("tr.sum");
    var ord = cols.map(function (c, k) { return k; });   // 화면 칸 순서 → 처음 칸 번호
    var sortK = -1, sortD = 0, flt = cols.map(function () { return ""; });
    var isNum = function (k) { return cols[k].n === 1 || cols[k].n === 2 || cols[k].n === 3; };
    function cellTxt(tr, k) { return tr.children[ord.indexOf(k)].textContent; }
    function val(i, k) { var v = rows[i][k]; return cols[k].n === "h" ? cellTxt(trs[i], k) : v; }
    var ths = [].slice.call(head.children);
    ths.forEach(function (th, k) {
      th.setAttribute("data-k", k);
      th.title = "누르면 정렬 · 끌어서 칸 순서 바꾸기";
      th.style.cursor = "pointer";
      th.insertAdjacentHTML("beforeend", '<span class="sa"></span>');
    });
    // 필터 줄 (줄이 5개 넘을 때) : 표 위 [찾기] 단추로 켜고 끔.  켠 상태는 같은 표를 다시 그려도 유지 (끄면 찾던 글자는 지움)
    var fr = null;
    if (o.filter !== false && rows.length > 5) {
      fr = tb.tHead.insertRow(-1);
      fr.className = "flt";
      cols.forEach(function (c, k) {
        var th = document.createElement("th");
        th.setAttribute("data-k", k);
        th.innerHTML = '<input type="search" class="fi' + (isNum(k) ? " n" : "") + '" placeholder="' + (isNum(k) ? "&gt;0, 1~9" : "찾기") + '" aria-label="' + esc(c.t) + ' 필터">';
        fr.appendChild(th);
      });
      fr.querySelectorAll("input").forEach(function (inp) {
        inp.oninput = function () { flt[+inp.parentNode.getAttribute("data-k")] = inp.value.trim(); draw(); };
        inp.onclick = function (e) { e.stopPropagation(); };
      });
      var bt = document.createElement("div");
      bt.className = "tbar";
      bt.innerHTML = '<button type="button" class="btn sm fbtn" aria-pressed="false">찾기</button>';
      el.insertBefore(bt, el.firstChild);
      var fb = bt.querySelector("button"), fkey = el.id || "";
      var setF = function (on, keep) {
        fr.style.display = on ? "" : "none";
        fb.classList.toggle("on", on);
        fb.setAttribute("aria-pressed", on ? "true" : "false");
        fb.textContent = on ? "찾기 닫기" : "찾기";
        FLT_ON[fkey] = on;
        if (on) {
          setTimeout(function () { var hh = head.offsetHeight; fr.querySelectorAll("th").forEach(function (th) { th.style.top = hh + "px"; }); }, 0);
          if (!keep) { var f1 = fr.querySelector("input"); if (f1) f1.focus(); }
        } else if (flt.some(Boolean)) {
          fr.querySelectorAll("input").forEach(function (inp) { inp.value = ""; });
          flt = cols.map(function () { return ""; });
          draw();
        }
      };
      fb.onclick = function () { setF(fr.style.display === "none"); };
      setF(!!FLT_ON[fkey], true);
    }
    function pass(i) {
      for (var k = 0; k < cols.length; k++) {
        var f = flt[k]; if (!f) continue;
        if (isNum(k)) {
          var n = S.num(rows[i][k]), m, ff = f.replace(/,/g, "");
          if ((m = ff.match(/^(-?[\d.]+)\s*~\s*(-?[\d.]+)$/))) { if (n < +m[1] || n > +m[2]) return false; continue; }
          if ((m = ff.match(/^(>=|<=|>|<|=)\s*(-?[\d.]+)$/))) {
            var x = +m[2];
            if (!(m[1] === ">=" ? n >= x : m[1] === "<=" ? n <= x : m[1] === ">" ? n > x : m[1] === "<" ? n < x : n === x)) return false;
            continue;
          }
        }
        if (cellTxt(trs[i], k).toLowerCase().indexOf(f.toLowerCase()) < 0) return false;
      }
      return true;
    }
    function draw() {
      var idx = trs.map(function (tr, i) { return i; });
      if (sortK >= 0 && sortD) {
        var k = sortK, num = isNum(k);
        idx.sort(function (a, b) {
          var x = val(a, k), y = val(b, k), c;
          if (num) c = S.num(x) - S.num(y);
          else c = String(x == null ? "" : x).localeCompare(String(y == null ? "" : y), "ko", {numeric: true});
          return c * sortD || a - b;
        });
      }
      var shown = [];
      idx.forEach(function (i) { var ok = pass(i); trs[i].style.display = ok ? "" : "none"; body.appendChild(trs[i]); if (ok) shown.push(i); });
      if (sumTr) {
        body.appendChild(sumTr);
        var lab = -1;
        ord.forEach(function (k, p) {
          if (cols[k].n !== 1) { sumTr.children[p].textContent = ""; if (lab < 0) lab = p; return; }
          var t = 0; shown.forEach(function (i) { t += S.num(rows[i][k]); });
          sumTr.children[p].textContent = S.won(t);
        });
        if (lab >= 0) sumTr.children[lab].textContent = shown.length < rows.length ? "합계 (" + shown.length + "줄)" : "합계";
        // 합계 줄 계산 칸 (o.sumCalc = {칸 번호: function (sum) → 값}, sum(k) = 보이는 줄의 k 칸 합) : 비율 · 평균 같은 것
        if (o.sumCalc) {
          var sumOf = function (k) { var t = 0; shown.forEach(function (i) { t += S.num(rows[i][k]); }); return t; };
          ord.forEach(function (k, p) {
            var fn = o.sumCalc[k];
            if (!fn) return;
            var v = fn(sumOf);
            sumTr.children[p].textContent = v === null || v === undefined ? "" : typeof v === "string" ? v : !isFinite(v) ? "" : cols[k].n === 3 ? v.toFixed(2) + "%" : S.won(v);
          });
        }
      }
      ths.forEach(function (th) { th.querySelector(".sa").textContent = +th.getAttribute("data-k") === sortK && sortD ? (sortD > 0 ? " ▲" : " ▼") : ""; });
      // 엑셀 받기 : 이 표가 마지막 표이면 보이는 순서 · 칸 순서대로
      if (o.name && S.lastTable && S.lastTable.name === o.name) {
        S.lastTable.cols = ord.map(function (k) { return cols[k]; });
        S.lastTable.rows = shown.map(function (i) { return ord.map(function (k) { return rows[i][k]; }); });
      }
    }
    // 정렬
    ths.forEach(function (th) {
      th.addEventListener("click", function (e) {
        if (e.target.closest("input,button,a,label")) return;
        var k = +th.getAttribute("data-k");
        if (sortK !== k) { sortK = k; sortD = 1; } else sortD = sortD === 1 ? -1 : sortD === -1 ? 0 : 1;
        draw();
      });
    });
    // 칸 옮기기 (끌어다 놓기)
    var dragP = -1;
    function moveCol(from, to) {
      if (from === to || from < 0 || to < 0) return;
      var rs = [head].concat(fr ? [fr] : [], trs, sumTr ? [sumTr] : []);
      rs.forEach(function (r) {
        var c = r.children[from], ref = r.children[to];
        if (from < to) r.insertBefore(c, ref.nextSibling); else r.insertBefore(c, ref);
      });
      var k = ord.splice(from, 1)[0]; ord.splice(to, 0, k);
      draw();
    }
    ths.forEach(function (th) {
      th.draggable = true;
      th.addEventListener("dragstart", function (e) { dragP = [].indexOf.call(head.children, th); e.dataTransfer.effectAllowed = "move"; try { e.dataTransfer.setData("text/plain", "col"); } catch (x) {} th.classList.add("drag"); });
      th.addEventListener("dragend", function () { th.classList.remove("drag"); [].forEach.call(head.children, function (x) { x.classList.remove("over"); }); });
      th.addEventListener("dragover", function (e) { if (dragP < 0) return; e.preventDefault(); th.classList.add("over"); });
      th.addEventListener("dragleave", function () { th.classList.remove("over"); });
      th.addEventListener("drop", function (e) { e.preventDefault(); th.classList.remove("over"); moveCol(dragP, [].indexOf.call(head.children, th)); dragP = -1; });
    });
    if (fr || sumTr) draw();
  }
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
    tableTools(el, cols, rows, o);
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
