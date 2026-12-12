/* 주문관리 (사방넷 방식) 공통 : 매장 고르기, 파일 올리기, 표 (고르기 칸), 제품 고르기 창.  stat.js (St) 다음에 읽음 */
var Om = (function () {
  "use strict";
  var O = {}, esc = St.esc;

  // ---------------------------------------------------------------- 매장 : 주문관리는 매장 하나씩 (전체 매장 없음), 본사에서 켠 매장만 (OM_SHOPS)
  var KEY = "om_shop";
  var LIST = SHOPS.filter(function (s) { return (window.OM_SHOPS || []).indexOf(s.no) >= 0; });
  O.shops = LIST;
  function saved() { try { return localStorage.getItem(KEY) || ""; } catch (e) { return ""; } }
  var cur = St.f.shop || saved();
  if (!LIST.some(function (s) { return s.no === cur; })) cur = LIST.length ? LIST[0].no : "";
  O.shop = function () { return cur; };
  /** 매장이 여러 곳이면 고르기 상자 (el 안에) */
  O.shopBox = function (el, onChange) {
    if (typeof el === "string") el = St.$(el);
    if (!el || LIST.length < 2) return;
    el.innerHTML = '<label class="fl">매장<select class="in" id="om_shop" style="min-width:180px">' + LIST.map(function (s) {
      return '<option value="' + esc(s.no) + '"' + (s.no === cur ? " selected" : "") + ">" + esc(s.nm || s.no) + "</option>"; }).join("") + "</select></label>";
    St.$("om_shop").onchange = function () {
      cur = this.value;
      try { localStorage.setItem(KEY, cur); } catch (e) { }
      if (onChange) onChange();
    };
  };

  // ---------------------------------------------------------------- 서버
  function res(r) {
    if (r.status === 401) { location.href = CTX + "/stat/login"; throw new Error("login"); }
    return r.json().then(function (j) { if (!j.ok) { var e = new Error(j.err || "오류"); e.user = true; throw e; } return j; });
  }
  O.get = function (url, p) { return St.get(url, Object.assign({shop: cur}, p || {})); };
  O.post = function (url, p) { return St.post(url, Object.assign({shop: cur}, p || {})); };
  /** 파일 올리기 : p 의 값 + file */
  O.up = function (url, file, p) {
    var fd = new FormData();
    fd.append("shop", cur);
    for (var k in p || {}) if (p[k] !== undefined && p[k] !== null) fd.append(k, p[k]);
    if (file) fd.append("file", file);
    return fetch(CTX + url, {method: "POST", credentials: "same-origin", headers: {"X-CSRF": CSRF}, body: fd}).then(res);
  };
  O.err = function (e) {
    if (e && e.message === "login") return;
    alert(e && e.user ? e.message : "서버에 연결하지 못했습니다. 잠시 뒤 다시 해 주세요.");
  };
  /** 파일 고르기 창을 띄우고 고르면 on(file) */
  O.pickFile = function (on, accept) {
    var i = document.createElement("input");
    i.type = "file";
    i.accept = accept || ".xlsx,.xls,.csv,.htm,.html";
    i.onchange = function () { if (i.files[0]) on(i.files[0]); };
    i.click();
  };

  // ---------------------------------------------------------------- 표 : cols = [{k, t, n(1 숫자), f(값, 줄) → html}], o = {check, key, click, empty, sum}
  O.grid = function (el, cols, rows, o) {
    o = o || {};
    if (typeof el === "string") el = St.$(el);
    if (!rows || !rows.length) { el.innerHTML = '<div class="empty">' + (o.empty || "자료가 없습니다") + "</div>"; el._sel = function () { return []; }; return; }
    var key = o.key || "id", h = '<div class="tw"><table class="t"><thead><tr>';
    if (o.check) h += '<th style="width:34px"><input type="checkbox" class="om_all"></th>';
    cols.forEach(function (c) { h += '<th class="' + (c.n ? "n" : "") + '">' + esc(c.t) + "</th>"; });
    h += "</tr></thead><tbody>";
    var sum = {};
    rows.forEach(function (r, i) {
      h += '<tr data-i="' + i + '"' + (o.click ? ' class="click"' : "") + ">";
      if (o.check) h += '<td><input type="checkbox" class="om_ck" data-i="' + i + '"></td>';
      cols.forEach(function (c) {
        var v = r[c.k], t;
        if (c.f) t = c.f(v, r);
        else if (c.n) { t = St.won(v); if (St.num(v) < 0) t = '<span class="neg">' + t + "</span>"; }
        else t = esc(v == null ? "" : v);
        if (c.n) sum[c.k] = (sum[c.k] || 0) + St.num(v);
        h += '<td class="' + (c.n ? "n" : "") + '"' + (c.w ? ' style="max-width:' + c.w + 'px;overflow:hidden;text-overflow:ellipsis" title="' + esc(v == null ? "" : v) + '"' : "") + ">" + t + "</td>";
      });
      h += "</tr>";
    });
    if (o.sum !== false && rows.length > 1 && cols.some(function (c) { return c.n && c.sum !== false; })) {
      h += '<tr class="sum">' + (o.check ? "<td></td>" : "");
      cols.forEach(function (c, k) { h += '<td class="' + (c.n ? "n" : "") + '">' + (k === 0 ? "합계 " + rows.length + "건" : c.n && c.sum !== false ? St.won(sum[c.k]) : "") + "</td>"; });
      h += "</tr>";
    }
    el.innerHTML = h + "</tbody></table></div>";
    var all = el.querySelector(".om_all"), cks = el.querySelectorAll(".om_ck");
    if (all) all.onchange = function () { cks.forEach(function (c) { c.checked = all.checked; }); if (o.onCheck) o.onCheck(); };
    cks.forEach(function (c) { c.onclick = function (e) { e.stopPropagation(); if (o.onCheck) o.onCheck(); }; });
    if (o.click) el.querySelectorAll("tbody tr[data-i]").forEach(function (tr) {
      tr.onclick = function (e) {
        if (e.target.tagName === "INPUT" || e.target.tagName === "BUTTON" || e.target.tagName === "A") return;
        el.querySelectorAll("tr.sel").forEach(function (x) { x.classList.remove("sel"); });
        tr.classList.add("sel");
        o.click(rows[+tr.getAttribute("data-i")]);
      };
    });
    el._sel = function () { var r = []; cks.forEach(function (c) { if (c.checked) r.push(rows[+c.getAttribute("data-i")]); }); return r; };
    el._ids = function () { return el._sel().map(function (r) { return r[key]; }); };
  };
  O.sel = function (el) { el = typeof el === "string" ? St.$(el) : el; return el && el._sel ? el._sel() : []; };

  // ---------------------------------------------------------------- 창
  /** 창 만들기 (한 번만) : id, 제목, 본문 html, 아래 버튼 html */
  O.dlg = function (id, title, body, foot) {
    var d = St.$(id);
    if (!d) {
      d = document.createElement("div");
      d.className = "dlg";
      d.id = id;
      document.body.appendChild(d);
      d.addEventListener("click", function (e) { if (e.target === d) St.dlg(id, false); });
    }
    d.innerHTML = '<div style="max-width:' + (O.dlgW || 640) + 'px"><h3>' + esc(title) + "</h3>" + body +
      '<div style="display:flex;gap:8px;justify-content:flex-end;flex-wrap:wrap">' + (foot || "") + '<button type="button" class="btn" data-close>닫기</button></div></div>';
    d.querySelector("[data-close]").onclick = function () { St.dlg(id, false); };
    St.dlg(id, true);
    O.dlgW = 0;
    return d;
  };

  /**
   * 제품 고르기 (맵핑 · 주문 제품 바꾸기) : init = [{cd, nm, qty}], on(items) → [{cd, qty}]
   *   검색해서 누르면 아래 목록에 들어감, 수량 고치기 · 빼기
   */
  O.pickItems = function (title, info, init, on) {
    var list = (init || []).map(function (x) { return {cd: x.cd, nm: x.nm || "", qty: x.qty || 1}; });
    O.dlgW = 760;
    var d = O.dlg("dlg_pick", title,
      (info ? '<div class="note">' + info + "</div>" : "") +
      '<div style="display:flex;gap:8px"><input class="in" id="pk_q" placeholder="제품코드 · 제품명 · 브랜드 · 바코드" style="flex:1"><button type="button" class="btn" id="pk_go">찾기</button></div>' +
      '<div id="pk_res" style="max-height:220px;overflow:auto"></div>' +
      '<b style="font-size:14px">고른 제품 (여러 개면 세트로 나눠 출고)</b><div id="pk_list"></div>',
      '<button type="button" class="btn pri" id="pk_ok">저장</button>');
    function drawList() {
      var el = St.$("pk_list");
      if (!list.length) { el.innerHTML = '<div class="empty">위에서 찾아 눌러 주세요</div>'; return; }
      el.innerHTML = '<table class="t"><thead><tr><th>제품코드</th><th>제품명</th><th class="n">수량</th><th></th></tr></thead><tbody>' +
        list.map(function (x, i) {
          return "<tr><td>" + esc(x.cd) + "</td><td>" + esc(x.nm) + '</td><td class="n"><input class="in" type="number" min="1" style="width:80px;height:32px" data-q="' + i + '" value="' + esc(x.qty) +
            '"></td><td><button type="button" class="btn sm red" data-x="' + i + '">빼기</button></td></tr>';
        }).join("") + "</tbody></table>";
      el.querySelectorAll("[data-q]").forEach(function (q) { q.onchange = function () { list[+q.getAttribute("data-q")].qty = Math.max(1, St.num(q.value) || 1); }; });
      el.querySelectorAll("[data-x]").forEach(function (b) { b.onclick = function () { list.splice(+b.getAttribute("data-x"), 1); drawList(); }; });
    }
    function find() {
      O.get("/stat/om/items.json", {q: St.$("pk_q").value, pick: "Y"}).then(function (j) {
        var el = St.$("pk_res");
        if (!j.rows.length) { el.innerHTML = '<div class="empty">찾은 제품이 없습니다. [제품 · 맵핑] 에서 먼저 등록해 주세요</div>'; return; }
        el.innerHTML = '<table class="t"><tbody>' + j.rows.map(function (r, i) {
          return '<tr class="click" data-i="' + i + '"><td>' + esc(r.item_cd) + "</td><td>" + esc(r.brand_nm || "") + "</td><td>" + esc(r.item_nm) + (r.opt_nm ? " <small>(" + esc(r.opt_nm) + ")</small>" : "") +
            '</td><td class="n">' + St.won(r.price) + "</td></tr>";
        }).join("") + "</tbody></table>";
        el.querySelectorAll("tr[data-i]").forEach(function (tr) {
          tr.onclick = function () {
            var r = j.rows[+tr.getAttribute("data-i")];
            var have = list.filter(function (x) { return x.cd === r.item_cd; })[0];
            if (have) have.qty++; else list.push({cd: r.item_cd, nm: (r.brand_nm ? "[" + r.brand_nm + "] " : "") + r.item_nm + (r.opt_nm ? " (" + r.opt_nm + ")" : ""), qty: 1});
            drawList();
          };
        });
      }).catch(O.err);
    }
    St.$("pk_go").onclick = find;
    St.$("pk_q").onkeydown = function (e) { if (e.key === "Enter") find(); };
    St.$("pk_ok").onclick = function () {
      if (!list.length) { alert("제품을 하나 이상 골라 주세요"); return; }
      on(list.map(function (x) { return {cd: x.cd, qty: x.qty}; }), function () { St.dlg("dlg_pick", false); });
    };
    drawList();
    setTimeout(function () { St.$("pk_q").focus(); }, 50);
    return d;
  };

  O.stTag = function (s, nm) {
    var c = {M: "r", W: "y", C: "g", R: "b", X: "s"}[s] || "s";
    return '<span class="tag ' + c + '">' + esc(nm || s) + "</span>";
  };
  O.today = function () { return St.ymd(new Date()); };
  return O;
})();
