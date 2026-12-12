<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<script src="${ctx}/resources/stat/om.js?v=20261209"></script>
<div class="filters"><div id="shopbox"></div>
  <label class="fl">찾기<input class="in" id="q" placeholder="제품코드 · 제품명 · 브랜드 · 바코드"></label>
  <label class="fl" style="flex-direction:row;align-items:center;gap:6px;padding-bottom:10px"><input type="checkbox" id="all"> 모든 제품</label>
  <div style="display:flex;gap:8px;align-items:flex-end"><button type="button" class="btn pri" id="b_go">조회</button></div></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel"><div class="hd"><h2>본사 현재고</h2><button type="button" class="btn sm" id="x_stock">엑셀 받기</button></div><div id="stock"></div>
    <span class="note">본사 현재고 = 매장 POS 가 올린 재고 − 아직 POS 에 반영 안 된 쇼핑몰 출고 + 아직 반영 안 된 반품.  출고 가능 = 본사 현재고 − 출고 대기.<br>
    쇼핑몰 출고는 출고 확정 때부터 빼고, 마감하면 [재고 반영 자료] 가 되어 매장 POS 가 받아 재고에서 뺍니다. 마감한 주문의 반품은 반품 처리 때 바로 자료가 됩니다.</span></section>
  <section class="panel"><div class="hd"><h2>재고 반영 자료 (POS 로 내려갈 자료)</h2>
    <button type="button" class="btn sm" id="x_move">엑셀 받기</button><button type="button" class="btn sm pri" id="b_done">고른 자료 POS 반영 완료로 표시</button></div>
    <div id="moves"></div>
    <span class="note">매장 POS 가 /api/om/moves 로 받아 재고에 반영하고 /api/om/ack 로 알리면 [반영] 으로 바뀝니다. POS 에서 손으로 반영했으면 골라서 [반영 완료로 표시] 를 누르세요. 반영한 자료는 7일 동안 보입니다.</span></section>
</div>
<script>
(function () {
  var data;
  var SC = [{k: "item_cd", t: "제품코드"}, {k: "brand_nm", t: "브랜드"}, {k: "item_nm", t: "제품명", w: 280}, {k: "opt_nm", t: "옵션"}, {k: "pos_qty", t: "POS 재고", n: 1},
    {k: "out_qty", t: "미반영 출고", n: 1}, {k: "ret_qty", t: "미반영 반품", n: 1},
    {k: "hq_qty", t: "본사 현재고", n: 1, f: function (v) { var t = St.won(v); return St.num(v) < 0 ? '<span class="neg">' + t + "</span>" : "<b>" + t + "</b>"; }},
    {k: "wait_qty", t: "출고 대기", n: 1}, {k: "avail", t: "출고 가능", n: 1, f: function (v) { var t = St.won(v); return St.num(v) < 0 ? '<span class="neg">' + t + " (부족)</span>" : t; }}];
  var MC = [{k: "pos_yn", t: "상태", f: function (v, r) { return v === "Y" ? '<span class="tag g">반영</span> <small>' + St.esc(r.pos_dt + " " + r.pos_by) + "</small>" : '<span class="tag y">대기</span>'; }},
    {k: "kind_nm", t: "구분", f: function (v, r) { return r.kind === "O" ? St.esc(v) : '<span class="tag b">' + St.esc(v) + "</span>"; }},
    {k: "mall_nm", t: "쇼핑몰"}, {k: "order_no", t: "주문번호"}, {k: "item_cd", t: "제품코드"}, {k: "item_nm", t: "제품명", w: 240}, {k: "qty", t: "수량", n: 1}, {k: "reg_dt", t: "만든 때"}];
  function load() {
    St.busy(St.$("out"), 1);
    Om.get("/stat/om/stock.json", {q: St.$("q").value, all: St.$("all").checked ? "Y" : ""}).then(function (j) {
      data = j;
      var wait = j.moves.filter(function (m) { return m.pos_yn === "N"; }), short = j.rows.filter(function (r) { return St.num(r.avail) < 0; });
      var so = 0, sr = 0;
      j.rows.forEach(function (r) { so += St.num(r.out_qty); sr += St.num(r.ret_qty); });
      St.$("kpis").innerHTML = St.kpi("미반영 쇼핑몰 출고", St.won(so) + "개", "POS 재고에서 아직 안 뺀 수량", "c-blue") +
        St.kpi("미반영 반품", St.won(sr) + "개", "POS 재고에 아직 안 더한 수량") +
        St.kpi("반영 대기 자료", St.won(wait.length) + "줄", "마감 · 반품으로 생긴 자료") +
        St.kpi("출고 부족", St.won(short.length) + "개 제품", "출고 대기가 본사 현재고보다 많음", short.length ? "c-red" : "");
      Om.grid("stock", SC, j.rows, {sum: false, empty: St.$("all").checked ? "제품이 없습니다" : "쇼핑몰 출고 · 반품 · 출고 대기가 있는 제품이 없습니다 ([모든 제품] 을 켜면 모두 보임)"});
      Om.grid("moves", MC, j.moves, {check: true, key: "move_id", sum: false, empty: "재고 반영 자료가 없습니다"});
      if (!j.has_pos) St.toast("매장 POS 재고 (st_stock) 를 읽지 못해 POS 재고를 0 으로 봤습니다", 4000);
    }).catch(St.fail(St.$("stock"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function xls(name, cols, rows) {
    St.xlsx(name + "_" + Om.today() + ".xlsx", cols.map(function (c) { return c.t; }), rows.map(function (r) { return cols.map(function (c) { var v = r[c.k]; return c.n ? St.num(v) : v == null ? "" : String(v); }); }));
  }
  St.$("x_stock").onclick = function () { if (data) xls("본사현재고", SC, data.rows); };
  St.$("x_move").onclick = function () {
    if (!data) return;
    var sel = Om.sel("moves");
    xls("재고반영자료", MC.map(function (c) { return c.k === "pos_yn" ? {k: "pos_yn", t: "반영(Y/N)"} : c; }), sel.length ? sel : data.moves);
  };
  St.$("b_done").onclick = function () {
    var sel = Om.sel("moves").filter(function (m) { return m.pos_yn === "N"; });
    if (!sel.length) { alert("반영 대기 자료를 골라 주세요"); return; }
    if (!confirm(sel.length + "줄을 POS 재고에 반영했다고 표시할까요?\n(POS 에 실제로 반영했는지 먼저 확인해 주세요)")) return;
    Om.post("/stat/om/move_done", {ids: sel.map(function (m) { return m.move_id; }).join(",")}).then(function (j) { St.toast(j.count + "줄을 반영 완료로 표시했습니다"); load(); }).catch(Om.err);
  };
  St.$("b_go").onclick = load;
  St.$("q").onkeydown = function (e) { if (e.key === "Enter") load(); };
  Om.shopBox("shopbox", load);
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
