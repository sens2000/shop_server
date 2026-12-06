<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="매장 자료 지우기"/><c:set var="menu" value="purge"/>
<%@ include file="include/admin_top.jspf" %>
<style>
  .box { border: 1px solid #e5e7eb; border-radius: 10px; padding: 14px 18px; background: #fff; }
  .cnt td, .cnt th { padding: 4px 10px; }
  .cnt td.n { text-align: right; font-weight: 700; }
</style>
<h2 class="h5 fw-bold mb-2">매장 자료 지우기 (기간)</h2>
<div class="alert alert-warning py-2 small">
  본사 DB 에서만 지웁니다 (매장 POS 자료는 그대로).  <b>되돌릴 수 없으니</b> 먼저 DB 백업을 하세요.
  지운 기간을 POS 가 다시 보내면 (재전송) 다시 들어옵니다.
</div>
<div class="box mb-3">
  <div class="row g-2 align-items-end">
    <div class="col-md-3">
      <label class="form-label small mb-1">매장</label>
      <select id="shop" class="form-select form-select-sm"></select>
    </div>
    <div class="col-md-2">
      <label class="form-label small mb-1">시작일</label>
      <input id="d1" type="date" class="form-control form-control-sm">
    </div>
    <div class="col-md-2">
      <label class="form-label small mb-1">끝일</label>
      <input id="d2" type="date" class="form-control form-control-sm">
    </div>
    <div class="col-md-5">
      <div class="btn-group btn-group-sm" role="group">
        <button class="btn btn-outline-secondary" onclick="preset(5)">5년 전까지</button>
        <button class="btn btn-outline-secondary" onclick="preset(3)">3년 전까지</button>
        <button class="btn btn-outline-secondary" onclick="preset(1)">1년 전까지</button>
        <button class="btn btn-outline-secondary" onclick="presetYear()">올해</button>
      </div>
      <button class="btn btn-sm btn-primary ms-2" onclick="look()">건수 조회</button>
    </div>
  </div>
  <div class="mt-3">
    <label class="me-3"><input type="checkbox" class="kd" value="sale" checked> 매출 (판매 · 상세 · 결제 · 마감 비교)</label>
    <label class="me-3"><input type="checkbox" class="kd" value="card" checked> 카드 승인</label>
    <label class="me-3"><input type="checkbox" class="kd" value="point" checked> 포인트 이력</label>
    <label class="me-3"><input type="checkbox" class="kd" value="in"> 입고</label>
    <label class="me-3"><input type="checkbox" class="kd" value="pay"> 거래처 지급</label>
  </div>
  <div class="small text-muted mt-1">회원 · 상품 · 재고 · 거래처 같은 기본 자료는 지우지 않습니다.  입고 · 거래처 지급을 지우면 그 매장 미지급을 다시 계산합니다.</div>
</div>
<div id="err" class="alert alert-danger py-2 d-none"></div>
<div class="box mb-3 d-none" id="res">
  <h3 class="h6 fw-bold">지울 건수 <span id="res_t" class="text-muted small"></span></h3>
  <table class="cnt mb-3">
    <tr><th>매출</th><td class="n" id="c_sale"></td><td class="text-muted small" id="c_amt"></td></tr>
    <tr><th>카드 승인</th><td class="n" id="c_card"></td><td></td></tr>
    <tr><th>포인트 이력</th><td class="n" id="c_point"></td><td></td></tr>
    <tr><th>입고</th><td class="n" id="c_in"></td><td></td></tr>
    <tr><th>거래처 지급</th><td class="n" id="c_pay"></td><td></td></tr>
  </table>
  <div class="d-flex gap-2 align-items-center">
    <span class="small">확인 : 매장번호를 다시 입력</span>
    <input id="confirm" class="form-control form-control-sm" style="width:140px">
    <button class="btn btn-sm btn-danger" onclick="go()">고른 자료 지우기</button>
  </div>
</div>
<div class="box">
  <div class="small"><b>상태</b> : <span id="state">-</span></div>
  <div class="small text-muted mt-1" id="last"></div>
  <div class="small text-muted mt-1">지운 내역은 [DB 크기] 화면의 '정리 · 기록 내역' (종류 SHOPDEL) 에 남습니다.</div>
</div>
<script>
  var CSRF = "${fn:escapeXml(sessionScope.posCsrf)}";
  function $(i) { return document.getElementById(i); }
  function n(v) { return Number(v || 0).toLocaleString("ko-KR"); }
  function ymd(d) { return d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0") + "-" + String(d.getDate()).padStart(2, "0"); }
  // 기본 기간 : 처음 ~ (올해 - 5) 년 12월 31일  = 최근 5년 (올해 포함, 1월 1일부터) 을 남기고 그 전을 지움
  function preset(y) { var t = new Date(); $("d1").value = "2000-01-01"; $("d2").value = (t.getFullYear() - y) + "-12-31"; hideRes(); }
  function presetYear() { var t = new Date(); $("d1").value = t.getFullYear() + "-01-01"; $("d2").value = ymd(t); hideRes(); }
  function hideRes() { $("res").classList.add("d-none"); }
  function err(m) { var e = $("err"); if (m) { e.textContent = m; e.classList.remove("d-none"); } else e.classList.add("d-none"); }
  function show(j) {
    $("state").textContent = j.busy ? j.state || "지우는 중" : "쉬는 중";
    $("last").textContent = j.last || "";
    if (j.busy) setTimeout(poll, 2000);
  }
  function poll() { fetch(CTX + "/admin/purge.json").then(function (r) { return r.json(); }).then(show); }
  function init() {
    fetch(CTX + "/admin/purge.json").then(function (r) { return r.json(); }).then(function (j) {
      var s = $("shop"), h = '<option value="">-- 매장 --</option>';
      (j.shops || []).forEach(function (x) { h += '<option value="' + esc(x.shop_no) + '">' + esc(x.shop_no + "  " + x.shop_nm) + "</option>"; });
      s.innerHTML = h;
      show(j);
    });
    preset(5);
    ["shop", "d1", "d2"].forEach(function (i) { $(i).addEventListener("change", hideRes); });
  }
  function look() {
    err("");
    var q = "?shop=" + encodeURIComponent($("shop").value) + "&d1=" + $("d1").value + "&d2=" + $("d2").value;
    fetch(CTX + "/admin/purge.json" + q).then(function (r) { return r.json(); }).then(function (j) {
      show(j);
      if (j.err) { err(j.err); hideRes(); return; }
      var c = j.cnt;
      $("c_sale").textContent = n(c.sale) + "건"; $("c_amt").textContent = "매출액 " + n(c.sale_amt) + "원";
      $("c_card").textContent = n(c.card) + "줄"; $("c_point").textContent = n(c.point) + "줄";
      $("c_in").textContent = n(c["in"]) + "건"; $("c_pay").textContent = n(c.pay) + "줄";
      $("res_t").textContent = $("shop").value + " · " + $("d1").value + " ~ " + $("d2").value;
      $("confirm").value = "";
      $("res").classList.remove("d-none");
    });
  }
  function go() {
    var ks = [].slice.call(document.querySelectorAll(".kd:checked")).map(function (x) { return x.value; });
    if (!ks.length) { alert("지울 자료를 고르세요"); return; }
    if ($("confirm").value.trim() !== $("shop").value) { alert("확인용 매장번호가 다릅니다"); return; }
    if (!confirm($("shop").value + " 매장의 " + $("d1").value + " ~ " + $("d2").value + " 자료를 지웁니다.\n되돌릴 수 없습니다.  계속할까요?")) return;
    var b = new URLSearchParams();
    b.append("shop", $("shop").value); b.append("d1", $("d1").value); b.append("d2", $("d2").value);
    b.append("kinds", ks.join(",")); b.append("confirm", $("confirm").value.trim()); b.append("csrf", CSRF);
    fetch(CTX + "/admin/purge/run", { method: "POST", body: b }).then(function (r) { return r.json(); }).then(function (j) {
      if (!j.ok) { alert(j.err); return; }
      hideRes();
      setTimeout(poll, 800);
    });
  }
  init();
</script>
<%@ include file="include/admin_bottom.jspf" %>
