<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel" id="p_list" style="display:none">
    <div class="hd"><h2 id="l_title">회원 목록</h2>
      <label class="fl" style="flex-direction:row;align-items:center;gap:6px">등급<select class="in" id="l_grade" style="min-width:110px"></select></label>
      <label class="fl" style="flex-direction:row;align-items:center;gap:6px">관리자<select class="in" id="l_mgr" style="min-width:130px"></select></label>
      <button type="button" class="btn sm" id="l_close">닫기</button></div>
    <div class="chips" id="l_kinds" style="margin-bottom:8px"></div>
    <div class="note" id="l_note"></div>
    <div id="l_tbl"></div>
  </section>
  <div class="dlg" id="dlg_buy"><div style="max-width:900px;width:96%"><h3 id="b_t">구매 내역</h3>
    <div class="note" id="b_info" style="margin-bottom:8px"></div>
    <div class="chips" id="b_mode" style="margin-bottom:8px"></div>
    <div id="b_tbl" style="max-height:60vh;overflow:auto"></div>
    <div style="display:flex;gap:8px;margin-top:10px;align-items:center"><span class="note" id="b_note" style="flex:1"></span>
      <button type="button" class="btn" onclick="St.dlg('dlg_buy', false)">닫기</button></div>
  </div></div>
  <section class="panel"><div class="hd"><h2>회원에게 알리기</h2><a class="btn pri sm" href="${ctx}/stat/msg">알림톡 · 문자 보내기</a><a class="btn sm" href="${ctx}/stat/msg/hist">보낸 내역</a></div>
    <div class="note">조건 (마지막 구매 · 등급 · 생일 · 포인트) 으로 회원을 골라 알림톡 · 브랜드 메시지 · 문자를 보냅니다. 광고는 광고 동의 회원에게만 갑니다.</div></section>
  <div class="row r32">
    <section class="panel"><div class="hd"><h2>월별 새 회원 · 구매 회원</h2></div><div id="g_mon"></div>
      <div id="g_leg"></div></section>
    <section class="panel"><div class="hd"><h2>등급별 회원 · 매출 (기간)</h2></div><div id="grades"></div></section>
  </div>
  <div class="row">
    <section class="panel"><div class="hd"><h2>마지막 구매 뒤 지난 날 (휴면 빼고)</h2></div><div id="g_rec"></div><div id="rec_btn" class="chips"></div></section>
    <section class="panel"><div class="hd"><h2>나이</h2></div><div id="g_age"></div></section>
  </div>
  <section class="panel" id="p_shops"><div class="hd"><h2>매장별 회원</h2></div><div id="shops"></div></section>
  <section class="panel"><div class="hd"><h2>개인정보 보호</h2><button type="button" class="btn sm" id="b_csv">회원 명단 받기</button></div>
    <div class="note" id="pv"></div></section>
</div>
<script>
(function () {
  var data, REC = ["", "~30일", "31~60일", "61~90일", "91~180일", "180일~", "산 적 없음"];
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/members.json", St.f).then(function (j) { data = j; draw(); if (lkind) list(lkind); /* 기간 · 매장을 바꾸면 보던 목록도 다시 */ }).catch(St.fail(St.$("kpis"))).then(function () { St.busy(St.$("out"), 0); });
  }
  // ---- 인원수를 누르면 아래에 회원 목록 (이름은 다 보임 · 휴대폰은 가림)  2026-12-12
  var KINDS = [["all", "전체"], ["new", "새 회원"], ["buy", "구매 회원"], ["repeat", "2번 넘게 산"], ["dormant", "휴면"], ["mkt", "광고 동의"], ["birth", "이번 달 생일"]];
  var lkind = "", lgrade = "", lmgr = "";
  function opts(list, sel, none) {
    return '<option value="">전체</option>' + (none ? '<option value="(없음)"' + (sel === "(없음)" ? " selected" : "") + '>(없음)</option>' : "") +
      list.map(function (v) { return '<option' + (v === sel ? " selected" : "") + ">" + St.esc(v) + "</option>"; }).join("");
  }
  function list(kind) {
    lkind = kind;
    var p = St.$("p_list");
    p.style.display = "";
    St.$("l_kinds").innerHTML = KINDS.map(function (k) { return '<a class="chip' + (k[0] === kind ? " on" : "") + '" href="#" data-k="' + k[0] + '">' + k[1] + "</a>"; }).join("");
    St.busy(p, 1);
    var q = {kind: kind, from: St.f.from, to: St.f.to, shop: St.f.shop, grade: lgrade, mgr: lmgr};
    St.get("/stat/members/list.json", q).then(function (j) {
      St.$("l_title").textContent = j.title + " · " + St.won(j.rows.length) + "명";
      St.$("l_grade").innerHTML = opts(j.grades, lgrade, false);
      St.$("l_mgr").innerHTML = opts(j.mgrs, lmgr, true);
      var cols = [{t: "매장", n: 0}, {t: "회원번호", n: 0}, {t: "이름", n: 0}, {t: "휴대폰", n: 0}, {t: "등급", n: 0}, {t: "가입일", n: 0}, {t: "마지막 구매", n: 0},
        {t: "포인트", n: 1}, {t: "관리자", n: 0}, {t: "광고", n: 0}, {t: "휴면", n: 0}];
      if (j.buy) cols.push({t: "기간 구매 (회)", n: 1}, {t: "기간 구매액", n: 1});
      if (j.bday) cols.push({t: "생일 (올해)", n: 0});   // 음력 회원은 "MM-DD (음 MM-DD)"
      var meta = j.rows.map(function (r) { return [r.pop(), r[1]]; });   // [매장번호, 회원번호] (맨 끝 숨김 칸)
      if (SHOPS.length <= 1) { cols.shift(); j.rows.forEach(function (r) { r.shift(); }); }
      St.table("l_tbl", cols, j.rows, {name: "회원목록", empty: "해당 회원이 없습니다",
        click: function (r, i) { buys(meta[i][0], meta[i][1]); }});
      St.$("l_note").textContent = "휴대폰은 가려서 보여 줍니다. 본 기록이 남습니다.";
      p.scrollIntoView({behavior: "smooth", block: "start"});
    }).catch(St.fail(St.$("l_tbl"))).then(function () { St.busy(p, 0); });
  }
  // ---- 회원을 누르면 구매 내역 팝업 (전체 기간)  2026-12-12
  //   [구매일] 산 상품 줄을 최근 날짜부터 · [제품별] 같은 상품끼리 묶어 수량 합계
  var bj = null, bmode = "day";
  function buys(shop, mem) {
    bj = null;
    St.$("b_t").textContent = "구매 내역 · " + mem;
    St.$("b_info").textContent = "";
    St.$("b_note").textContent = "";
    St.$("b_tbl").innerHTML = '<div class="empty">읽는 중…</div>';
    St.chips("b_mode", [["day", "구매일 (최근 순)"], ["item", "제품별 (합계)"]], bmode, function (v) { bmode = v; bdraw(); });
    St.dlg("dlg_buy");
    St.get("/stat/members/buys.json", {shop: shop, mem: mem}).then(function (j) {
      bj = j;
      // 반품 줄은 수량을 빼기 (-) 로
      j.rows.forEach(function (r) { if (r[6] === "반품") r[4] = -Math.abs(St.num(r[4])); });
      St.$("b_t").textContent = "구매 내역 · " + (j.name || "") + " (" + j.mem + ")";
      St.$("b_info").textContent = [j.shop, j.hp, j.grade && "등급 " + j.grade, j.mgr && "관리자 " + j.mgr,
        "구매 " + St.won(j.rcpt) + "회", "순매출 합계 " + St.won(j.amt) + "원"].filter(Boolean).join(" · ");
      bdraw();
    }).catch(St.fail(St.$("b_tbl")));
  }
  function bdraw() {
    if (!bj) return;
    var keep = St.lastTable, rows, cols;   // 위쪽 [엑셀] 은 회원 목록 그대로
    if (bmode === "item") {
      var m = {}, list = [];
      bj.rows.forEach(function (r) {   // 최근 순이라 처음 만난 줄 = 최근 판매가 · 최근 구매일
        var k = r[5] || (r[1] + "\t" + r[2]), g = m[k];
        if (!g) { g = m[k] = [r[1], r[2], r[3], 0, r[0], 0]; list.push(g); }
        g[3] += St.num(r[4]);
        if (r[6] !== "반품") g[5]++;
      });
      list.sort(function (a, b) { return b[3] - a[3] || (a[4] < b[4] ? 1 : -1); });
      cols = [{t: "브랜드", n: 0}, {t: "제품명", n: 0}, {t: "판매가", n: 2}, {t: "수량", n: 1}, {t: "최근 구매일", n: 0}, {t: "구매 횟수", n: 1}];
      rows = list;
      St.$("b_note").textContent = "제품 " + St.won(list.length) + "가지 · 수량 많은 순 · 판매가는 마지막에 산 값";
    } else {
      cols = [{t: "구매일", n: 0}, {t: "브랜드", n: 0}, {t: "제품명", n: 0}, {t: "판매가", n: 2}, {t: "수량", n: 1}, {t: "구분", n: 0}];
      rows = bj.rows.map(function (r) { return [r[0], r[1], r[2], r[3], r[4], r[6]]; });
      St.$("b_note").textContent = "상품 " + St.won(rows.length) + "줄 · 최근 날짜부터 · 취소된 영수증은 빠짐";
    }
    St.table("b_tbl", cols, rows, {name: "구매내역_" + bj.mem, empty: "구매 내역이 없습니다"});
    St.lastTable = keep;
  }
  St.$("l_kinds").onclick = function (e) { var a = e.target.closest("[data-k]"); if (!a) return; e.preventDefault(); list(a.getAttribute("data-k")); };
  St.$("l_grade").onchange = function () { lgrade = this.value; list(lkind || "all"); };
  St.$("l_mgr").onchange = function () { lmgr = this.value; list(lkind || "all"); };
  St.$("l_close").onclick = function () { St.$("p_list").style.display = "none"; lkind = ""; };
  // 위 숫자 칸 : 전체 회원 · 새 회원 · 구매 회원 을 누르면 목록
  St.$("kpis").onclick = function (e) {
    var t = e.target.closest(".kpi"); if (!t || !t.getAttribute("data-k")) return;
    list(t.getAttribute("data-k"));
  };
  function draw() {
    var j = data, k = j.kpi;
    St.$("kpis").innerHTML =
      St.kpi("전체 회원", St.won(k.total) + "명", "휴면 " + St.won(k.dormant) + " · 광고 동의 " + St.won(k.mkt), "c-blue") +
      St.kpi("새 회원 (기간)", St.won(k.newm) + "명", "이번 달 생일 " + St.won(k.birth) + "명") +
      St.kpi("구매 회원 (기간)", St.won(k.buyers) + "명", "2번 넘게 산 회원 " + St.won(k.repeats) + " · " + St.pct(k.repeats, k.buyers), "c-teal") +
      St.kpi("포인트 잔액", St.money(k.pts) + "P", "회원 매출 " + St.money(k.amt));
    [].forEach.call(St.$("kpis").querySelectorAll(".kpi"), function (el, i) {
      var kd = ["all", "new", "buy"][i];
      if (!kd) return;
      el.setAttribute("data-k", kd);
      el.style.cursor = "pointer";
      el.title = "누르면 아래에 회원 목록";
    });
    St.bars("g_mon", j.months.map(function (r) { return r[0].slice(2); }), [{v: j.months.map(function (r) { return r[2]; }), name: "구매 회원"}, {v: j.months.map(function (r) { return r[1]; }), name: "새 회원", c: "#0E9F9A"}], {h: 210});
    St.$("g_leg").innerHTML = St.legend([["#1E5AA8", "구매 회원"], ["#0E9F9A", "새 회원"]]);
    St.table("grades", [{t: "등급", n: 0}, {t: "회원", n: 1}, {t: "구매 회원", n: 1}, {t: "매출", n: 1}, {t: "1인 평균", n: 2}], j.grades, {name: "등급별회원"});
    var rc = j.recency.map(function (r) { return [REC[r[0]], r[1]]; });
    St.hbars("g_rec", rc, {c: "#1E5AA8"});
    St.$("rec_btn").innerHTML = '<span class="note" style="align-self:center">이 회원에게 :</span>' + j.recency.filter(function (r) { return r[0] >= 4; }).map(function (r) {
      return '<a class="chip" style="display:inline-flex;align-items:center" href="' + CTX + "/stat/msg?rec=" + r[0] + (St.f.shop ? "&shop=" + encodeURIComponent(St.f.shop) : "") + '">' + REC[r[0]] + " " + St.won(r[1]) + "명 →</a>";
    }).join("");
    var AG = {1: "10대", 2: "20대", 3: "30대", 4: "40대", 5: "50대", 6: "60대~", 9: "모름"};
    St.hbars("g_age", j.ages.map(function (r) { return [AG[r[0]] || r[0], r[1], St.won(r[1]) + "명"]; }), {c: "#0E9F9A"});
    St.$("p_shops").style.display = SHOPS.length > 1 ? "" : "none";
    St.table("shops", [{t: "매장", n: 0}, {t: "회원", n: 1}, {t: "새 회원", n: 1}, {t: "구매 회원", n: 1}, {t: "휴면", n: 1}, {t: "광고 동의", n: 1}], j.shops, {name: "매장별회원"});
    St.$("pv").textContent = "화면 (회원 목록) 에는 이름은 그대로, 전화번호는 가려서 보여 줍니다. 명단 받기는 " + (WHO.dl ? "이 아이디는 가림 없이 받을 수 있고, " : "이름 · 전화를 가려서 (홍*동, 010-****-1234) 받고, ") + "받은 기록 (아이디 · 시각 · 인원) 을 남깁니다.";
  }
  St.$("b_csv").onclick = function () {
    if (!confirm("회원 명단을 받을까요? 받은 기록이 남습니다.")) return;
    location.href = CTX + "/stat/members.csv?shop=" + encodeURIComponent(St.f.shop || "");
  };
  St.redraw = function () { if (data) draw(); };
  St.filters({onGo: load});
  // 회원 엑셀 받기 · 명단 받기는 본사 관리자만 (2026-12-13)
  if (WHO.kind !== "H") {
    if (St.$("f_xls")) St.$("f_xls").style.display = "none";
    St.$("b_csv").style.display = "none";
  }
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
