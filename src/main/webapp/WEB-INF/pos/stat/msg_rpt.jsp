<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<div id="out" style="display:flex;flex-direction:column;gap:14px;max-width:760px">
  <section class="panel">
    <div class="hd"><h2>설정</h2><span class="note" id="r_upd"></span></div>
    <div style="display:flex;flex-direction:column;gap:14px">
      <label class="fl" id="r_shop_wrap">매장<select class="in" id="r_shop"></select></label>
      <label style="display:flex;gap:8px;align-items:center;font-weight:600"><input type="checkbox" id="r_use" style="width:20px;height:20px"> 매출 알림톡 보내기</label>
      <label class="fl">보낼 시각 (여러 개는 쉼표, 최대 6개)<input class="in" id="r_times" placeholder="13:00, 22:00" autocomplete="off"></label>
      <label class="fl">받는 휴대폰 (한 줄에 한 명, 최대 10명)<textarea class="in" id="r_hps" rows="6" placeholder="010-1234-5678&#10;010-2345-6789&#10;010-3456-7890" style="resize:vertical"></textarea></label>
      <label class="fl">알림톡 템플릿 코드<input class="in" id="r_tpl" value="shop25" style="max-width:220px" autocomplete="off"></label>
      <div style="display:flex;gap:8px"><button type="button" class="btn pri" id="r_save">저장</button></div>
      <span class="note">매장 POS 의 전송 프로그램 (pos_sync) 이 정한 시각에 매장 DB 의 매출로 보냅니다. POS 가 꺼져 있으면 켜진 뒤 2시간 안에 보내고, 그 뒤에는 건너뜁니다.
        새벽 5시 전 시각은 전날 영업일 매출을 보냅니다. 여기서 바꾼 설정은 10분 안에 POS 로 내려가고, POS [포스 설정 → 매출 알림톡] 에서 바꾼 것도 여기에 올라옵니다 (나중에 바꾼 쪽이 적용).
        카카오 채널이 없는 매장은 회사 공용 채널로 보냅니다.</span>
    </div>
  </section>
  <section class="panel">
    <div class="hd"><h2>최근 보낸 매출 알림톡</h2></div>
    <div id="r_recent"></div>
  </section>
</div>
<script>
(function () {
  var shop = St.f.shop || (SHOPS.length ? SHOPS[0].no : "");
  St.$("r_shop").innerHTML = St.shopOpts(shop, false);
  if (SHOPS.length <= 1) St.$("r_shop_wrap").style.display = "none";
  function fmtHp(d) { d = String(d || "").replace(/\D/g, ""); return d.length === 11 ? d.slice(0, 3) + "-" + d.slice(3, 7) + "-" + d.slice(7) : d.length === 10 ? d.slice(0, 3) + "-" + d.slice(3, 6) + "-" + d.slice(6) : d; }
  function show(c) {
    St.$("r_use").checked = c.use_yn === "Y";
    St.$("r_times").value = String(c.times || "").split(";").filter(Boolean).join(", ");
    St.$("r_hps").value = String(c.hps || "").split(";").filter(Boolean).map(fmtHp).join("\n");
    St.$("r_tpl").value = c.tpl || "shop25";
    St.$("r_upd").textContent = c.upd_dt ? "마지막 변경 " + c.upd_dt + " · " + (c.upd_by || "") : "아직 설정 없음";
  }
  function load() {
    St.get("/stat/msg/rpt.json", {shop: shop}).then(function (j) {
      show(j.cfg);
      var R = {S: '<span class="tag g">보냄</span>', T: '<span class="tag y">시험</span>', F: '<span class="tag r">실패</span>', W: '<span class="tag s">보내는 중</span>'};
      St.table("r_recent", [{t: "보낸 시각", n: 0}, {t: "영업일 · 시각", n: 0}, {t: "받는 휴대폰", n: 0}, {t: "결과", n: "h"}, {t: "실패 이유", n: 0}],
        j.recent.map(function (r) { return [r.at, String(r.slot || "").replace(":", " "), St.maskHp(r.hp), R[r.result] || r.result, r.err]; }),
        {empty: "아직 보낸 매출 알림톡이 없습니다", total: false});
    }).catch(St.fail(St.$("r_recent")));
  }
  St.$("r_shop").onchange = function () { shop = this.value; load(); };
  St.$("r_save").onclick = function () {
    var use = St.$("r_use").checked;
    var hps = St.$("r_hps").value.split(/[\n,;]+/).map(function (s) { return s.replace(/\D/g, ""); }).filter(Boolean);
    if (use && hps.length === 0) { St.toast("받는 휴대폰을 넣어 주세요"); return; }
    if (use && !St.$("r_times").value.trim()) { St.toast("보낼 시각을 넣어 주세요"); return; }
    St.post("/stat/msg/rpt", {shop: shop, use_yn: use ? "Y" : "N", times: St.$("r_times").value, hps: hps.join(";"), tpl: St.$("r_tpl").value})
      .then(function (j) { show(j.cfg); St.toast("저장했습니다. 10분 안에 매장 POS 에 적용됩니다."); }).catch(St.fail());
  };
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
