<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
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
    브랜드마다 방식을 고릅니다.  <b>입고평균</b> : 매입 기간 상품별 입고 평균가 (수량 가중) 로, 입고가 없는 상품은 그대로.
    <b>매입율</b> : 판매 줄 원가 = 정가 × 적용 매입율 (정가가 없는 상품은 판매가 × 매입율).  입고를 안 하는 매장은 매입율로 하세요.<br>
    매입율 = 원가금액 ÷ 정가금액.  적용 매입율을 고치면 매입율 방식으로 바뀝니다.  고른 브랜드만 적용하고, 영수증 판매원가 · 이익도 다시 계산합니다.  매장 POS 자료는 바뀌지 않고, 매장이 다시 보내도 본사 원가는 그대로 남습니다.
  </p>
</section>
<section class="panel" id="p_res" style="display:none">
  <div class="hd"><h2>브랜드별 정가 대비 매입율</h2>
    <div class="pp" style="display:flex;gap:8px;align-items:center">
      <label style="font-size:13px"><input type="checkbox" id="ck_all"> 모두 고르기</label>
      <button type="button" class="btn" id="b_lastsel" title="지난번에 적용한 브랜드를 고름 (방식 · 매입율은 지난번 값)">지난번 브랜드 고르기</button>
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
  // 브랜드마다 방식 : A 입고 평균가 (매입 기간 입고가 있을 때) · R 매입율 (정가 × 적용 매입율, 정가 없으면 판매가)
  var mode = [], rate = [];
  function est(r, i) {   // [적용 후 원가, 적용 후 매입율]
    if (mode[i] === "A") return [St.num(r[6]), r[7]];
    var rt = parseFloat(rate[i]);
    if (!(rt > 0)) return [St.num(r[4]), r[5]];
    var c = Math.round((St.num(r[3]) + St.num(r[13])) * rt / 100);
    return [c, St.num(r[3]) ? c * 100 / St.num(r[3]) : null];
  }
  function draw() {
    St.$("p_res").style.display = "";
    // 기본값 : 지난번 적용한 방식 · 매입율 (있으면), 없으면 입고 자료가 있으면 입고평균 · 없으면 지금 매입율
    mode = rows.map(function (r) {
      var hasA = St.num(r[9]) > 0 || St.num(r[6]) !== St.num(r[4]);
      if (r[15] === "R") return "R";
      if (r[15] === "A" && hasA) return "A";
      return St.num(r[9]) > 0 ? "A" : "R";
    });
    rate = rows.map(function (r, i) {
      var v = mode[i] === "R" && r[15] === "R" && r[16] != null ? r[16] : mode[i] === "A" ? r[7] : r[5];
      return v == null || (St.num(r[3]) === 0 && r[15] !== "R") ? "" : Number(v).toFixed(1);
    });
    var h = '<thead><tr><th class="ck"></th><th>브랜드</th><th class="n">판매수량</th><th class="n">정가금액</th><th class="n">지금 원가</th><th class="n">지금 매입율</th>' +
      '<th class="n">입고평균 매입율</th><th>방식</th><th class="n">적용 매입율 %</th><th class="n">적용 후 원가</th><th class="n">차이</th>' +
      '<th class="n">지난번</th><th class="n">입고 없는 상품</th><th class="n">매입기간 입고수량</th><th class="n">입고 매입율</th></tr></thead><tbody>';
    rows.forEach(function (r, i) {
      var can = St.num(r[14]) > 0, hasA = St.num(r[9]) > 0 || St.num(r[6]) !== St.num(r[4]);
      h += '<tr data-i="' + i + '"' + (can ? "" : ' class="off"') + '><td class="ck">' + (can ? '<input type="checkbox" class="bk" data-i="' + i + '">' : "") + "</td>" +
        "<td>" + esc(r[1]) + "</td><td class=n>" + won(r[2]) + "</td><td class=n>" + won(r[3]) + "</td><td class=n>" + won(r[4]) + "</td>" +
        "<td class=n><b>" + pct(r[5]) + "</b></td><td class=n>" + (hasA ? pct(r[7]) : "-") + "</td>" +
        "<td>" + (can ? '<select class="in md" data-i="' + i + '" style="padding:2px 4px">' + (hasA ? '<option value="A">입고평균</option>' : "") + '<option value="R">매입율</option></select>' : "") + "</td>" +
        '<td class="n">' + (can ? '<input class="in rt" data-i="' + i + '" value="' + esc(rate[i]) + '" style="width:70px;text-align:right;padding:2px 4px" inputmode="decimal">' : "") + "</td>" +
        '<td class="n nc"></td><td class="n nd"></td>' +
        '<td class="n" style="color:#64748b;font-size:12px">' + (r[15] ? (r[15] === "A" ? "입고평균" : Number(r[16]).toFixed(1) + "%") + "<br>" + esc(r[17] || "") : "") + "</td>" +
        "<td class=n>" + won(r[10]) + "</td><td class=n>" + won(r[11]) + "</td><td class=n>" + pct(r[12]) + "</td></tr>";
    });
    if (!rows.length) h += '<tr><td colspan="15" class="empty">매출 기간에 판매가 없습니다</td></tr>';
    else h += '<tr class="sum"><td></td><td>합계</td><td class=n id="t2"></td><td class=n id="t3"></td><td class=n id="t4"></td><td class=n id="t5"></td><td></td><td></td><td></td>' +
      '<td class=n id="tc"></td><td class=n id="td"></td><td></td><td></td><td class=n id="t11"></td><td></td></tr>';
    St.$("tb").innerHTML = h + "</tbody>";
    St.$("ck_all").checked = false;
    var tb = St.$("tb");
    tb.querySelectorAll(".bk").forEach(function (c) { c.onchange = calc; });
    tb.querySelectorAll(".md").forEach(function (s) {
      var i = +s.getAttribute("data-i"); s.value = mode[i];
      s.onchange = function () {
        mode[i] = s.value;
        if (mode[i] === "A") { rate[i] = rows[i][7] == null ? "" : Number(rows[i][7]).toFixed(1); tb.querySelector('.rt[data-i="' + i + '"]').value = rate[i]; }
        tick(i); calc();
      };
    });
    tb.querySelectorAll(".rt").forEach(function (x) {
      var i = +x.getAttribute("data-i");
      x.oninput = function () {
        rate[i] = x.value.trim();
        if (mode[i] !== "R") { mode[i] = "R"; tb.querySelector('.md[data-i="' + i + '"]').value = "R"; }   // 매입율을 고치면 매입율 방식
        tick(i); calc();
      };
    });
    calc();
  }
  function tick(i) { var c = St.$("tb").querySelector('.bk[data-i="' + i + '"]'); if (c) c.checked = true; }
  function calc() {
    var t = [0, 0, 0, 0, 0, 0], n = 0, d = 0, cnt = 0;
    St.$("tb").querySelectorAll("tr[data-i]").forEach(function (tr) {
      var i = +tr.getAttribute("data-i"), r = rows[i], ck = tr.querySelector(".bk"), on = ck && ck.checked;
      var e = on ? est(r, i) : [St.num(r[4]), r[5]], df = e[0] - St.num(r[4]);
      tr.querySelector(".nc").innerHTML = on ? "<b>" + won(e[0]) + "</b> <span style=\"color:#64748b\">(" + pct(e[1]) + ")</span>" : '<span style="color:#94a3b8">' + won(r[4]) + "</span>";
      tr.querySelector(".nd").innerHTML = on && df ? '<span class="' + (df > 0 ? "up" : "dn") + '">' + (df > 0 ? "+" : "") + won(df) + "</span>" : "";
      t[0] += St.num(r[2]); t[1] += St.num(r[3]); t[2] += St.num(r[4]); t[3] += e[0]; t[5] += St.num(r[11]);
      if (on) { cnt++; d += df; n += mode[i] === "A" ? St.num(r[9]) : St.num(r[14]); }
    });
    if (St.$("t2")) {
      St.$("t2").textContent = won(t[0]); St.$("t3").textContent = won(t[1]); St.$("t4").textContent = won(t[2]);
      St.$("t5").textContent = t[1] ? (t[2] * 100 / t[1]).toFixed(2) + "%" : "-";
      St.$("tc").textContent = won(t[3]) + (t[1] ? " (" + (t[3] * 100 / t[1]).toFixed(2) + "%)" : "");
      St.$("td").textContent = (t[3] - t[2] > 0 ? "+" : "") + won(t[3] - t[2]); St.$("t11").textContent = won(t[5]);
    }
    St.$("sel_info").textContent = cnt ? "브랜드 " + cnt + "개 · 줄 약 " + won(n) + " · 원가 " + (d > 0 ? "+" : "") + won(d) : "";
  }
  function picked() { return [].slice.call(St.$("tb").querySelectorAll(".bk:checked")).map(function (c) { return +c.getAttribute("data-i"); }); }
  St.$("ck_all").onchange = function () { var on = this.checked; St.$("tb").querySelectorAll(".bk").forEach(function (c) { c.checked = on; }); calc(); };
  St.$("b_lastsel").onclick = function () {
    var n = 0;
    St.$("tb").querySelectorAll(".bk").forEach(function (c) { var r = rows[+c.getAttribute("data-i")]; c.checked = !!r[15]; if (r[15]) n++; });
    calc();
    if (!n) St.toast("지난번에 적용한 브랜드가 없습니다");
  };
  St.$("b_go").onclick = load;
  St.$("b_last").onclick = function () { last(); load(); };
  ["in1", "in2", "s1", "s2", "c_shop"].forEach(function (id) { var e = St.$(id); if (e) e.addEventListener("change", function () { St.$("p_res").style.display = "none"; cur = null; }); });
  St.$("b_apply").onclick = function () {
    var p = picked();
    if (!cur) { St.toast("먼저 조회하세요"); return; }
    if (!p.length) { St.toast("적용할 브랜드를 고르세요"); return; }
    var bad = p.filter(function (i) { var v = parseFloat(rate[i]); return mode[i] === "R" && !(v > 0 && v <= 200); });
    if (bad.length) { St.toast(rows[bad[0]][1] + " : 적용 매입율을 0 ~ 200 사이로 넣으세요"); return; }
    var sn = cur.shop ? (SHOPS.filter(function (s) { return s.no === cur.shop; })[0] || {}).nm || cur.shop : (SHOPS.length > 1 ? "볼 수 있는 매장 모두" : (SHOPS[0] || {}).nm);
    var desc = p.map(function (i) { return rows[i][1] + (mode[i] === "A" ? " (입고평균)" : " (" + parseFloat(rate[i]) + "%)"); }).join(", ");
    if (!confirm("매장 : " + sn + "\n매출 기간 " + cur.s1 + " ~ " + cur.s2 + " 판매 원가를 바꿉니다.\n" +
      "입고평균 = 매입 기간 " + cur.in1 + " ~ " + cur.in2 + " 입고 평균가,  % = 정가 × 매입율\n\n" + desc.slice(0, 500) +
      "\n\n되돌리려면 다시 적용해야 합니다.  계속할까요?")) return;
    var b = Object.assign({}, cur, {brands: p.map(function (i) { var e = est(rows[i], i); return "b:" + mode[i] + ":" + (mode[i] === "R" ? parseFloat(rate[i]) : (e[1] == null ? "" : Number(e[1]).toFixed(2))) + ":" + rows[i][0]; }).join("\t")});
    St.post("/stat/cost/apply", b).then(function (j) {
      St.toast("적용했습니다 : 판매 줄 " + won(j.lines) + " · 영수증 " + won(j.rcpt), 5000);
      load();
    }).catch(function (e) { St.toast(e.user ? e.message : "적용하지 못했습니다"); });
  };
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
