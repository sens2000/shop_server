<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/top.jspf" %>
<style>
  .cf { display:flex; flex-wrap:wrap; gap:12px 18px; align-items:flex-end; }
  .cf .fl { display:flex; flex-direction:column; gap:4px; font-size:13px; color:#475569; }
  .cf .pp { display:flex; gap:6px; align-items:center; }
  #tb td.ck, #tb th.ck { text-align:center; width:34px; }
  #tb tr.off td { color:#94a3b8; }
  .up { color:#dc2626; } .dn { color:#2563eb; }
  .note2 { font-size:12px; color:#64748b; line-height:1.6; }
</style>
<section class="panel">
  <div class="cf">
    <label class="fl" id="w_shop" style="display:none">매장<select class="in" id="c_shop" style="min-width:180px"></select></label>
    <label class="fl">매입 기간 (입고 평균가)<span class="pp"><input type="date" class="in" id="in1"> ~ <input type="date" class="in" id="in2"></span></label>
    <label class="fl">매출 기간 (원가 바꿀 판매)<span class="pp"><input type="date" class="in" id="s1"> ~ <input type="date" class="in" id="s2"></span></label>
    <div class="pp">
      <button type="button" class="btn" id="b_last">둘 다 지난 달</button>
      <button type="button" class="btn pri" id="b_go">조회</button>
    </div>
  </div>
  <p class="note2" style="margin:10px 0 0">
    매입 기간의 상품별 입고 평균가 (수량 가중) 를 매출 기간 판매 줄의 원가로 바꿉니다.  매입 기간에 입고가 없는 상품은 그대로입니다.<br>
    매입율 = 원가금액 ÷ 정가금액.  고른 브랜드만 적용하고, 영수증 판매원가 · 이익도 다시 계산합니다.  매장 POS 자료는 바뀌지 않습니다.
  </p>
</section>
<section class="panel" id="p_res" style="display:none">
  <div class="hd"><h2>브랜드별 정가 대비 매입율</h2>
    <div class="pp" style="display:flex;gap:8px;align-items:center">
      <label style="font-size:13px"><input type="checkbox" id="ck_all"> 모두 고르기</label>
      <span id="sel_info" style="font-size:13px;color:#475569"></span>
      <button type="button" class="btn pri" id="b_apply">고른 브랜드 적용</button>
    </div>
  </div>
  <div class="tw"><table class="t" id="tb"></table></div>
</section>
<script>
(function () {
  var rows = [], cur = null, esc = St.esc, won = St.won;
  function ymd(d) { return d.getFullYear() + "-" + ("0" + (d.getMonth() + 1)).slice(-2) + "-" + ("0" + d.getDate()).slice(-2); }
  function last() {
    var t = new Date(), f = ymd(new Date(t.getFullYear(), t.getMonth() - 1, 1)), e = ymd(new Date(t.getFullYear(), t.getMonth(), 0));
    St.$("in1").value = f; St.$("in2").value = e; St.$("s1").value = f; St.$("s2").value = e;
  }
  if (SHOPS.length > 1) { St.$("w_shop").style.display = ""; St.$("c_shop").innerHTML = St.shopOpts(St.f.shop); }
  last();
  function pct(v) { return v == null ? "-" : Number(v).toFixed(2) + "%"; }
  function q() {
    return {shop: SHOPS.length > 1 ? St.$("c_shop").value : "", in1: St.$("in1").value, in2: St.$("in2").value, s1: St.$("s1").value, s2: St.$("s2").value};
  }
  function load() {
    var p = q();
    St.get("/stat/cost.json", p).then(function (j) { cur = p; rows = j.rows || []; draw(); })
      .catch(function (e) { St.toast(e.user ? e.message : "조회하지 못했습니다"); });
  }
  function draw() {
    St.$("p_res").style.display = "";
    var h = '<thead><tr><th class="ck"></th><th>브랜드</th><th class="n">판매수량</th><th class="n">정가금액</th><th class="n">지금 원가</th><th class="n">지금 매입율</th>' +
      '<th class="n">적용 후 원가</th><th class="n">적용 후 매입율</th><th class="n">차이</th><th class="n">바뀌는 줄</th><th class="n">입고 없는 상품</th>' +
      '<th class="n">매입기간 입고수량</th><th class="n">입고 매입율</th></tr></thead><tbody>';
    var t = [0, 0, 0, 0, 0, 0];
    rows.forEach(function (r, i) {
      var can = St.num(r[9]) > 0, d = St.num(r[8]);
      t[0] += St.num(r[2]); t[1] += St.num(r[3]); t[2] += St.num(r[4]); t[3] += St.num(r[6]); t[4] += St.num(r[9]); t[5] += St.num(r[11]);
      h += '<tr' + (can ? "" : ' class="off"') + '><td class="ck">' + (can ? '<input type="checkbox" class="bk" data-i="' + i + '">' : "") + "</td>" +
        "<td>" + esc(r[1]) + "</td><td class=n>" + won(r[2]) + "</td><td class=n>" + won(r[3]) + "</td><td class=n>" + won(r[4]) + "</td>" +
        "<td class=n><b>" + pct(r[5]) + "</b></td><td class=n>" + won(r[6]) + "</td><td class=n><b>" + pct(r[7]) + "</b></td>" +
        '<td class="n ' + (d > 0 ? "up" : d < 0 ? "dn" : "") + '">' + (d > 0 ? "+" : "") + won(d) + "</td>" +
        "<td class=n>" + won(r[9]) + "</td><td class=n>" + won(r[10]) + "</td><td class=n>" + won(r[11]) + "</td><td class=n>" + pct(r[12]) + "</td></tr>";
    });
    if (!rows.length) h += '<tr><td colspan="13" class="empty">매출 기간에 판매가 없습니다</td></tr>';
    else h += '<tr class="sum"><td></td><td>합계</td><td class=n>' + won(t[0]) + "</td><td class=n>" + won(t[1]) + "</td><td class=n>" + won(t[2]) + "</td><td class=n>" +
      (t[1] ? (t[2] * 100 / t[1]).toFixed(2) + "%" : "-") + "</td><td class=n>" + won(t[3]) + "</td><td class=n>" + (t[1] ? (t[3] * 100 / t[1]).toFixed(2) + "%" : "-") +
      "</td><td class=n>" + won(t[3] - t[2]) + "</td><td class=n>" + won(t[4]) + "</td><td></td><td class=n>" + won(t[5]) + "</td><td></td></tr>";
    St.$("tb").innerHTML = h + "</tbody>";
    St.$("ck_all").checked = false;
    St.$("tb").querySelectorAll(".bk").forEach(function (c) { c.onchange = info; });
    info();
  }
  function picked() { return [].slice.call(St.$("tb").querySelectorAll(".bk:checked")).map(function (c) { return rows[+c.getAttribute("data-i")]; }); }
  function info() {
    var p = picked(), n = 0, d = 0;
    p.forEach(function (r) { n += St.num(r[9]); d += St.num(r[8]); });
    St.$("sel_info").textContent = p.length ? "브랜드 " + p.length + "개 · 줄 " + won(n) + " · 원가 " + (d > 0 ? "+" : "") + won(d) : "";
  }
  St.$("ck_all").onchange = function () { var on = this.checked; St.$("tb").querySelectorAll(".bk").forEach(function (c) { c.checked = on; }); info(); };
  St.$("b_go").onclick = load;
  St.$("b_last").onclick = function () { last(); load(); };
  ["in1", "in2", "s1", "s2", "c_shop"].forEach(function (id) { var e = St.$(id); if (e) e.addEventListener("change", function () { St.$("p_res").style.display = "none"; cur = null; }); });
  St.$("b_apply").onclick = function () {
    var p = picked();
    if (!cur) { St.toast("먼저 조회하세요"); return; }
    if (!p.length) { St.toast("적용할 브랜드를 고르세요"); return; }
    var sn = cur.shop ? (SHOPS.filter(function (s) { return s.no === cur.shop; })[0] || {}).nm || cur.shop : (SHOPS.length > 1 ? "볼 수 있는 매장 모두" : (SHOPS[0] || {}).nm);
    if (!confirm("매장 : " + sn + "\n매입 기간 " + cur.in1 + " ~ " + cur.in2 + " 의 입고 평균가를\n매출 기간 " + cur.s1 + " ~ " + cur.s2 + " 판매 원가로 적용합니다.\n" +
      "브랜드 " + p.length + "개 : " + p.map(function (r) { return r[1]; }).join(", ").slice(0, 300) + "\n\n되돌리려면 다른 기간으로 다시 적용해야 합니다.  계속할까요?")) return;
    var b = Object.assign({}, cur, {brands: p.map(function (r) { return "b:" + r[0]; }).join("\t")});
    St.post("/stat/cost/apply", b).then(function (j) {
      St.toast("적용했습니다 : 판매 줄 " + won(j.lines) + " · 영수증 " + won(j.rcpt), 5000);
      load();
    }).catch(function (e) { St.toast(e.user ? e.message : "적용하지 못했습니다"); });
  };
  load();
})();
</script>
<%@ include file="include/bottom.jspf" %>
