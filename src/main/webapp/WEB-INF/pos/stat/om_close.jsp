<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<script src="${ctx}/resources/stat/om.js?v=20261209"></script>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel"><div class="hd"><h2>쇼핑몰별 매출 · 지급 (출고일 기준)</h2></div><div id="malls"></div>
    <span class="note">매출 = 상품 판매 금액 + 배송비 (쇼핑몰이 배송비를 지급하지 않으면 빼고),  수수료 = 매출 − 지급,  지급 = 쇼핑몰 설정 (수수료율 또는 주문서 정산금액) 으로 계산.<br>
    마감하면 그때의 지급 금액이 주문마다 저장되어, 나중에 쇼핑몰 수수료율을 바꿔도 마감한 금액은 그대로입니다.  [마감] 은 고른 기간 안의 아직 마감 안 된 출고 확정 주문 (출고일) 과,
    이미 마감한 주문의 반품 (반품일, 지급 금액을 뺌) 을 묶습니다.  마감한 출고와 반품은 [재고 반영] 자료가 되어 매장 POS 재고에 반영됩니다.</span></section>
  <div class="row">
    <section class="panel"><div class="hd"><h2>월별</h2></div><div id="mon"></div></section>
    <section class="panel"><div class="hd"><h2>마감 내역</h2></div><div id="closes"></div><span class="note">줄을 누르면 주문 목록 · 입금 확인 · 마감 취소</span></section>
  </div>
</div>
<script>
(function () {
  var data, MALLS = [];
  function load() {
    St.busy(St.$("out"), 1);
    Om.get("/stat/om/close.json", Object.assign({}, St.f, {shop: Om.shop(), mall: St.$("f_mall") ? St.$("f_mall").value : ""})).then(function (j) { data = j; draw(); })
      .catch(St.fail(St.$("malls"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, t = {cnt: 0, sale: 0, fee: 0, pay: 0, open: 0, openCnt: 0, recv: 0, closed: 0};
    j.rows.forEach(function (r) { t.cnt += r[2]; t.sale += St.num(r[6]); t.fee += St.num(r[7]); t.pay += St.num(r[8]); t.openCnt += r[9] + (r[14] || 0); t.open += St.num(r[11]); t.ret = (t.ret || 0) + (r[13] || 0); });
    j.closes.forEach(function (c) { t.closed += St.num(c.pay_amt); if (c.recv_amt != null) t.recv += St.num(c.recv_amt); });
    St.$("kpis").innerHTML =
      St.kpi("매출", St.money(t.sale) + "원", "출고 확정 " + St.won(t.cnt) + "건" + (t.ret ? " · 마감 뒤 반품 " + St.won(t.ret) + "건" : "")) +
      St.kpi("수수료", St.money(t.fee) + "원", "매출의 " + St.pct(t.fee, t.sale), "c-red") +
      St.kpi("지급 금액", St.money(t.pay) + "원", "마감 " + St.money(t.pay - t.open) + " · 미마감 " + St.money(t.open), "c-blue") +
      St.kpi("미마감", St.won(t.openCnt) + "건", "지급 예정 " + St.money(t.open) + "원");
    var cols = [{t: "쇼핑몰", n: 0}, {t: "주문", n: 1}, {t: "반품", n: 1}, {t: "수량", n: 1}, {t: "상품 금액", n: 1}, {t: "배송비", n: 1}, {t: "매출", n: 1}, {t: "수수료", n: 1}, {t: "지급", n: 1},
      {t: "미마감 건", n: 1}, {t: "미마감 지급", n: 1}, {t: "수수료율", n: 0}, {t: "", n: "h"}];
    var rows = j.rows.map(function (r) {
      return [r[1], r[2], r[13] || 0, St.num(r[3]), St.num(r[4]), St.num(r[5]), St.num(r[6]), St.num(r[7]), St.num(r[8]), r[9] + (r[14] || 0), St.num(r[11]), r[12] == null ? "" : St.num(r[12]) + "%",
        r[9] || r[14] ? '<button type="button" class="btn sm pri" data-close="' + St.esc(r[0]) + '">마감</button>' : ""];
    });
    St.table("malls", cols, rows, {name: "쇼핑몰별정산", empty: "쇼핑몰이 없습니다. [쇼핑몰 · 엑셀 설정] 에서 추가해 주세요"});
    St.$("malls").querySelectorAll("[data-close]").forEach(function (b) {
      b.onclick = function (e) { e.stopPropagation(); doClose(b.getAttribute("data-close")); };
    });
    St.table("mon", [{t: "월", n: 0}, {t: "주문", n: 1}, {t: "반품", n: 1}, {t: "상품 금액", n: 1}, {t: "배송비", n: 1}, {t: "매출", n: 1}, {t: "수수료", n: 1}, {t: "지급", n: 1}],
      j.mon.map(function (r) { return [r[0], r[1], r[7] || 0, St.num(r[2]), St.num(r[3]), St.num(r[4]), St.num(r[5]), St.num(r[6])]; }), {empty: "출고 확정 주문이 없습니다"});
    Om.grid("closes", [{k: "mall_nm", t: "쇼핑몰"}, {k: "d1", t: "기간", f: function (v, r) { return St.esc(v + " ~ " + r.d2); }}, {k: "ord_cnt", t: "주문", n: 1}, {k: "ret_cnt", t: "반품", n: 1},
      {k: "sale_amt", t: "매출", n: 1}, {k: "fee_amt", t: "수수료", n: 1}, {k: "pay_amt", t: "지급 예정", n: 1},
      {k: "recv_amt", t: "받은 금액", n: 1, f: function (v, r) { if (v == null) return '<span class="tag y">입금 전</span>'; var d = St.num(v) - St.num(r.pay_amt); return St.won(v) + (d ? ' <span class="' + (d < 0 ? "neg" : "") + '">(' + (d > 0 ? "+" : "") + St.won(d) + ")</span>" : ""); }},
      {k: "recv_dt", t: "입금일"}], j.closes, {click: closeDlg, empty: "기간 안의 마감이 없습니다"});
    St.lastTable = {name: "쇼핑몰별정산", cols: cols.slice(0, 12), rows: rows.map(function (r) { return r.slice(0, 12); })};
  }

  function doClose(cd) {
    var m = data.rows.filter(function (r) { return r[0] === cd; })[0];
    if (!m) return;
    var memo = prompt(m[1] + " 를 마감합니다.\n기간 : " + data.from + " ~ " + data.to + "\n미마감 출고 " + m[9] + "건" + (m[14] ? ", 마감 뒤 반품 " + m[14] + "건" : "") + ", 지급 예정 " + St.won(m[11]) + "원\n\n메모 (없으면 비워 두기) :", "");
    if (memo === null) return;
    Om.post("/stat/om/close_do", {mall_cd: cd, from: data.from, to: data.to, memo: memo}).then(function (j) {
      St.toast("마감했습니다 : 출고 " + j.cnt + "건" + (j.ret ? ", 반품 " + j.ret + "건" : "") + ", 지급 예정 " + St.won(j.pay) + "원", 4000);
      load();
    }).catch(Om.err);
  }

  function closeDlg(c) {
    Om.dlgW = 960;
    Om.dlg("dlg_close", c.mall_nm + " 마감 " + c.d1 + " ~ " + c.d2,
      '<div style="display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:10px">' +
      '<div class="fl">매출<b>' + St.won(c.sale_amt) + '</b></div><div class="fl">수수료<b>' + St.won(c.fee_amt) + '</b></div><div class="fl">지급 예정<b>' + St.won(c.pay_amt) + "</b></div>" +
      '<div class="fl">마감한 때<b>' + St.esc(c.reg_dt) + "</b></div>" +
      '<label class="fl">받은 금액 (비우면 입금 전)<input class="in" id="c_amt" type="number" value="' + (c.recv_amt == null ? "" : St.num(c.recv_amt)) + '"></label>' +
      '<label class="fl">입금일<input class="in" id="c_dt" type="date" value="' + (c.recv_dt || Om.today()) + '"></label>' +
      '<label class="fl" style="grid-column:span 2">메모<input class="in" id="c_memo" value="' + St.esc(c.memo) + '"></label></div><div id="c_list" style="max-height:340px;overflow:auto"></div>',
      '<button type="button" class="btn red" id="c_undo">마감 취소</button><button type="button" class="btn" id="c_x">주문 엑셀 받기</button><button type="button" class="btn pri" id="c_save">입금 저장</button>');
    var det = [];
    Om.get("/stat/om/close_detail.json", {close_id: c.close_id}).then(function (j) {
      det = j.rows;
      Om.grid("c_list", [{k: "kind", t: "구분"}, {k: "out_dt", t: "출고 · 반품일"}, {k: "order_no", t: "주문번호"}, {k: "item_nm", t: "상품명", w: 240}, {k: "opt_nm", t: "옵션", w: 140}, {k: "qty", t: "수량", n: 1},
        {k: "amt", t: "상품 금액", n: 1}, {k: "ship_fee", t: "배송비", n: 1}, {k: "settle_amt", t: "엑셀 정산", n: 1}, {k: "fee_amt", t: "수수료", n: 1}, {k: "pay_amt", t: "지급", n: 1}], det);
    }).catch(Om.err);
    St.$("c_save").onclick = function () {
      Om.post("/stat/om/close_recv", {close_id: c.close_id, recv_amt: St.$("c_amt").value, recv_dt: St.$("c_dt").value, memo: St.$("c_memo").value})
        .then(function () { St.dlg("dlg_close", false); St.toast("저장했습니다"); load(); }).catch(Om.err);
    };
    St.$("c_undo").onclick = function () {
      if (!confirm("이 마감을 취소할까요? 주문은 미마감으로 돌아갑니다.")) return;
      Om.post("/stat/om/close_undo", {close_id: c.close_id}).then(function () { St.dlg("dlg_close", false); St.toast("마감을 취소했습니다"); load(); }).catch(Om.err);
    };
    St.$("c_x").onclick = function () {
      St.xlsx("마감_" + c.mall_nm + "_" + c.d1 + "_" + c.d2 + ".xlsx", ["구분", "출고 · 반품일", "주문번호", "주문상세번호", "상품명", "옵션", "수량", "상품 금액", "배송비", "엑셀 정산", "수수료", "지급", "수취인", "송장번호"],
        det.map(function (r) { return [r.kind, r.out_dt, r.order_no, r.line_no, r.item_nm || "", r.opt_nm || "", St.num(r.qty), St.num(r.amt), St.num(r.ship_fee), r.settle_amt == null ? "" : St.num(r.settle_amt), St.num(r.fee_amt), St.num(r.pay_amt), r.rcv_nm || "", r.inv_no || ""]; }));
    };
  }

  St.redraw = function () { if (data) draw(); };
  St.filters({shop: false, extra: '<div id="shopbox"></div><label class="fl">쇼핑몰<select class="in" id="f_mall"><option value="">전체</option></select></label>', onGo: load});
  Om.shopBox("shopbox", function () { loadMalls(); load(); });
  function loadMalls() {
    Om.get("/stat/om/malls.json").then(function (j) {
      MALLS = j.malls;
      St.$("f_mall").innerHTML = '<option value="">전체</option>' + MALLS.map(function (m) { return '<option value="' + St.esc(m.mall_cd) + '">' + St.esc(m.mall_nm) + "</option>"; }).join("");
    }).catch(function () { });
  }
  loadMalls();
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
