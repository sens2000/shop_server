<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel"><div class="hd"><h2>보는 방법</h2></div><div class="chips" id="views"></div></section>
  <section class="panel"><div class="hd"><h2 id="v_title">카드사별 승인 · 수수료</h2></div><div id="v_tbl"></div><span class="note" id="v_note"></span></section>
  <div class="row">
    <section class="panel"><div class="hd"><h2>일별 카드 승인</h2></div><div id="g_daily"></div><div id="g_leg"></div></section>
    <section class="panel"><div class="hd"><h2>입금 예정 (오늘부터 7일)</h2></div><div id="dep"></div><span class="note">승인일에 카드사별 입금일 (영업일) 을 더한 예상입니다. 공휴일은 빼지 않습니다.</span></section>
  </div>
  <div class="row">
    <section class="panel" style="grid-column:1 / -1"><div class="hd"><h2>POS 매출 ↔ 카드 승인 맞춰보기</h2><span id="diffcnt"></span><button type="button" class="btn sm" id="b_diff">차이 있는 날만</button></div>
      <div id="recon"></div><span class="note">POS 카드 결제 합계와 카드 승인 (VAN) 합계를 날짜 · 매장별로 비교합니다. 단말기로만 결제하고 POS 에 넣지 않은 건, POS 에 없는 취소를 찾습니다.</span></section>
  </div>
  <section class="panel"><div class="hd"><h2>승인 내역</h2><span class="note" id="l_note"></span></div><div id="list"></div>
    <div style="display:flex;gap:8px;justify-content:flex-end"><button type="button" class="btn sm" id="pg_prev">이전</button><button type="button" class="btn sm" id="pg_next">다음</button></div></section>
  <section class="panel" id="feepanel" style="display:none"><div class="hd"><h2>카드사 수수료율 · 입금일 (본사)</h2></div>
    <div id="fees"></div>
    <div style="display:flex;flex-wrap:wrap;gap:10px;align-items:flex-end">
      <label class="fl">매장<select class="in" id="fe_shop"></select></label>
      <label class="fl">카드사 (* = 나머지)<input class="in" id="fe_card" value="*"></label>
      <label class="fl">수수료율 %<input class="in" id="fe_rate" inputmode="decimal" placeholder="1.5"></label>
      <label class="fl">입금 (영업일)<input class="in" id="fe_days" inputmode="numeric" value="2"></label>
      <button type="button" class="btn pri" id="fe_save">저장</button>
    </div>
    <span class="note">카드사 이름은 승인 자료의 발급사 이름과 같게 적습니다 (예: 신한카드). 매장 * 는 모든 매장 기본값입니다.</span>
  </section>
  <section class="panel"><div class="note">카드번호는 앞 6자리 · 뒤 4자리만 보관합니다 (가운데는 POS 에서 이미 가려서 보냄). 승인 자료는 POS 가 승인할 때 기록한 것 (tb_card_appr) 을 받아 보여 줍니다. 시험 승인은 뺍니다.</div></section>
</div>
<script>
(function () {
  var VIEWS = [["card", "카드사별"], ["daily", "일별"], ["shop", "매장별"], ["hour", "시간대"], ["inst", "할부"], ["input", "승인 방식"], ["easy", "결제 종류 (간편결제)"]];
  if (SHOPS.length < 2) VIEWS = VIEWS.filter(function (v) { return v[0] !== "shop"; });
  var view = "card", page = 0, diff = "", data;
  var ex = '<label class="fl">카드사<select class="in" id="f_card"><option value="">전체</option></select></label>' +
    '<label class="fl">구분<select class="in" id="f_tr"><option value="">승인 + 취소</option><option value="A">승인만</option><option value="C">취소만</option></select></label>' +
    '<label class="fl">승인번호 · 카드 끝 4자리<input class="in" id="f_q" inputmode="numeric" placeholder="예: 30128841 / 7890" style="width:180px"></label>';
  St.chips("views", VIEWS, view, function (v) { view = v; load(); });
  function load() {
    St.busy(St.$("out"), 1);
    var p = Object.assign({view: view, card: St.$("f_card").value, tr: St.$("f_tr").value, q: St.$("f_q").value, page: page, diff: diff}, St.f);
    St.get("/stat/card.json", p).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("v_tbl"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, k = j.kpi;
    St.$("kpis").innerHTML =
      St.kpi("카드 승인", St.money(k.appr) + "원", St.won(k.apprCnt) + "건", "c-blue") +
      St.kpi("취소", St.money(k.cxl) + "원", St.won(k.cxlCnt) + "건", "c-red") +
      St.kpi("순 카드 매출", St.money(k.net) + "원", "같은 기간 매출의 " + St.pct(k.net, k.sales)) +
      St.kpi("입금 예정 (수수료 뺀)", St.money(k.dep) + "원", "수수료 " + St.won(k.fee) + "원 · 평균 " + St.num(k.feeRate).toFixed(2) + "%", "c-teal");
    var sel = St.$("f_card"), cur = sel.value;
    sel.innerHTML = '<option value="">전체</option>' + j.cardNames.map(function (n) { return '<option' + (n === cur ? " selected" : "") + ">" + St.esc(n) + "</option>"; }).join("");
    if (cur && j.cardNames.indexOf(cur) < 0) sel.insertAdjacentHTML("beforeend", "<option selected>" + St.esc(cur) + "</option>");
    var nm = (VIEWS.filter(function (v) { return v[0] === view; })[0] || [])[1];
    if (view === "card") {
      St.$("v_title").textContent = "카드사별 승인 · 수수료";
      St.table("v_tbl", [{t: "카드사", n: 0}, {t: "승인 건수", n: 1}, {t: "승인", n: 1}, {t: "취소 건수", n: 1}, {t: "취소", n: 1}, {t: "순 금액", n: 1}, {t: "수수료율", n: 3}, {t: "수수료", n: 1}, {t: "입금 예정", n: 1}],
        j.cards, {name: "카드사별", click: function (r) { St.$("f_card").value = r[0]; page = 0; load(); }});
      St.$("v_note").textContent = "카드사를 누르면 그 카드사만 봅니다. 수수료율은 아래 설정값 (예상)입니다.";
    } else {
      St.$("v_title").textContent = nm;
      St.table("v_tbl", j.table.cols, j.table.rows, {name: "카드_" + nm});
      St.$("v_note").textContent = "";
    }
    St.bars("g_daily", j.daily.map(function (r) { return r[0].slice(5); }), [{v: j.daily.map(function (r) { return r[1]; }), name: "승인"}, {v: j.daily.map(function (r) { return r[2]; }), name: "취소", c: "#F87171"}], {h: 220});
    St.$("g_leg").innerHTML = St.legend([["#1E5AA8", "승인"], ["#F87171", "취소"]]);
    St.$("diffcnt").innerHTML = j.diffDays ? '<span class="tag r">차이 ' + j.diffDays + "일</span>" : '<span class="tag g">모두 맞음</span>';
    St.table("recon", [{t: "날짜", n: 0}, {t: "매장", n: 0}, {t: "POS 카드 매출", n: 1}, {t: "카드 승인 (VAN)", n: 1}, {t: "차이", n: 1}, {t: "확인", n: "h"}],
      j.recon.map(function (r) { return [r[0], r[1], r[2], r[3], r[4], r[5] ? '<b class="c-red">' + St.esc(r[5]) + "</b>" : '<span class="c-teal" style="font-weight:700">맞음</span>']; }),
      {total: false, empty: "비교할 자료가 없습니다"});
    St.table("dep", [{t: "입금일", n: 0}, {t: "카드사", n: 0}, {t: "건수", n: 1}, {t: "입금 예정", n: 1}], j.deposit, {empty: "7일 안 입금 예정이 없습니다"});
    var A = '<b class="c-blue">승인</b>', C = '<b class="c-red">취소</b>';
    St.table("list", [{t: "승인 일시", n: 0}, {t: "매장", n: 0}, {t: "영수증", n: 0}, {t: "카드사", n: 0}, {t: "카드번호", n: 0}, {t: "할부", n: 0}, {t: "승인번호", n: 0}, {t: "금액", n: 2}, {t: "구분", n: "h"}, {t: "방식", n: "h"}],
      j.list.map(function (r) {
        return [r[0], r[1], r[2] || "-", r[3], r[4], r[5] > 1 ? r[5] + "개월" : "일시불", r[6], r[7], (r[8] === "C" ? C : A) + (r[10] === "X" ? ' <span class="tag s">취소됨</span>' : ""),
          r[9] === "V" ? "POS 연동" : r[9] === "M" ? '<span class="c-amber">단말기 승인</span>' : "-"];
      }), {total: false, empty: "승인 내역이 없습니다"});
    St.$("l_note").textContent = St.won(j.total) + "건 중 " + (j.total ? (j.page * 50 + 1) + "~" + Math.min(j.total, j.page * 50 + 50) : 0);
    St.$("pg_prev").disabled = j.page <= 0;
    St.$("pg_next").disabled = (j.page + 1) * 50 >= j.total;
    St.lastTable = view === "card" ? {name: "카드사별", cols: [{t: "카드사"}, {t: "승인 건수"}, {t: "승인"}, {t: "취소 건수"}, {t: "취소"}, {t: "순 금액"}, {t: "수수료율"}, {t: "수수료"}, {t: "입금 예정"}], rows: j.cards} : St.lastTable;
    if (WHO.kind === "H") {
      St.$("feepanel").style.display = "";
      St.table("fees", [{t: "매장", n: 0}, {t: "카드사", n: 0}, {t: "수수료율", n: 3}, {t: "입금 (영업일)", n: 2}, {t: "", n: "h"}],
        j.fees.map(function (r) { return [r[0] === "*" ? "모든 매장" : r[0], r[1] === "*" ? "나머지 카드사" : r[1], r[2], r[3], '<button type="button" class="btn sm red" data-del="' + St.esc(r[0] + "|" + r[1]) + '">지우기</button>']; }),
        {total: false, click: function (r, i) { var f = j.fees[i]; St.$("fe_shop").value = f[0]; St.$("fe_card").value = f[1]; St.$("fe_rate").value = f[2]; St.$("fe_days").value = f[3]; }});
      St.$("fees").querySelectorAll("[data-del]").forEach(function (b) {
        b.onclick = function (e) {
          e.stopPropagation();
          var p = b.getAttribute("data-del").split("|");
          if (!confirm("이 수수료율을 지울까요?")) return;
          St.post("/stat/card_fee", {shop: p[0], card: p[1], del: "Y"}).then(load).catch(St.fail());
        };
      });
    }
  }
  St.$("b_diff").onclick = function () { diff = diff ? "" : "Y"; this.classList.toggle("on", !!diff); load(); };
  St.$("pg_prev").onclick = function () { if (page > 0) { page--; load(); } };
  St.$("pg_next").onclick = function () { page++; load(); };
  St.redraw = function () { if (data) draw(); };
  St.filters({extra: ex, onGo: function () { page = 0; load(); }});
  St.$("f_q").onkeydown = function (e) { if (e.key === "Enter") { page = 0; load(); } };
  if (WHO.kind === "H") {
    St.$("fe_shop").innerHTML = '<option value="*">모든 매장</option>' + St.shopOpts("", false);
    St.$("fe_save").onclick = function () {
      St.post("/stat/card_fee", {shop: St.$("fe_shop").value, card: St.$("fe_card").value, rate: St.$("fe_rate").value, days: St.$("fe_days").value})
        .then(function () { St.toast("저장했습니다"); load(); }).catch(St.fail());
    };
  }
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
