<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="매장 자료 삭제"/><c:set var="menu" value="shops"/>
<%@ include file="include/admin_top.jspf" %>
<div class="d-flex justify-content-between align-items-center mb-3">
  <h2 class="h5 fw-bold m-0">매장 자료 삭제 · ${fn:escapeXml(shop)} ${fn:escapeXml(s.shop_nm)}</h2>
  <a href="${ctx}/admin/shop?no=${fn:escapeXml(shop)}">← 매장으로</a>
</div>
<c:choose><c:when test="${empty s}">
  <div class="alert alert-warning" style="max-width:760px">없는 매장번호입니다. 이미 지웠을 수 있습니다. <a href="${ctx}/admin/shops">매장 목록</a></div>
</c:when><c:otherwise>
<div class="card card-body mb-3" style="max-width:760px">
  <div class="alert alert-danger small mb-3">
    <b>지운 자료는 되돌릴 수 없습니다 (백업 없음).</b>  본사 DB (sens_pos) 의 이 매장 자료만 지우고, 문자 서버 (ipserver) 자료와 매장 PC 의 POS 자료는 그대로입니다.
    매장 PC 가 켜져 있으면 전송 프로그램이 자료를 다시 올릴 수 있으니, 먼저 매장 상태를 <b>정지</b>로 바꾸세요.
    <div class="mt-1">마지막 매출 수신 : <b>${empty s.last_send ? '-' : s.last_send}</b> · 상태 : <b>${s.status == 'S' ? '정지' : s.status == 'L' ? '판매 제한' : '사용 중'}</b></div>
  </div>
  <div class="mb-2 fw-bold">지우는 방법</div>
  <label class="d-block mb-2"><input type="radio" name="mode" value="DATE" class="form-check-input" checked>
    <b>날짜 이전 거래 자료만</b> <span class="small text-muted">매출 · 결제 · 입고 · 카드 승인 · 외상 · 거래처 지급 · 마감 · 재고조사 · 장바구니 · 문자 내역.  회원 · 제품 · 재고 · 설정 · 매장번호는 남김</span></label>
  <div class="d-flex gap-2 align-items-center mb-3 ms-4">
    <input type="date" class="form-control form-control-sm" id="before" style="max-width:180px" max="${today}">
    <span class="small">이전 (그날은 남김)</span>
  </div>
  <label class="d-block mb-3"><input type="radio" name="mode" value="ALL" class="form-check-input">
    <b class="text-danger">전체 삭제</b> <span class="small text-muted">이 매장의 모든 자료 + 매장번호까지.  매장 목록에서 사라집니다</span></label>
  <div class="mb-3"><button type="button" class="btn btn-outline-secondary btn-sm" id="b_cnt">지울 건수 보기</button> <span class="small text-muted" id="cnt_msg"></span></div>
  <div id="cnt_t" class="small mb-3"></div>
  <div class="d-flex gap-2 align-items-center flex-wrap">
    <input class="form-control form-control-sm" id="confirm" placeholder="확인 : 매장번호 ${fn:escapeXml(shop)} 입력" style="max-width:260px" autocomplete="off">
    <button type="button" class="btn btn-danger btn-sm" id="b_run" disabled>지우기</button>
  </div>
  <div id="st" class="small mt-3"></div>
</div>
<script>
(function () {
  var CTX = "${ctx}", CSRF = "${fn:escapeXml(sessionScope.posCsrf)}", SHOP = "${fn:escapeXml(shop)}", counted = "";
  function $(id) { return document.getElementById(id); }
  function esc(v) { return String(v == null ? "" : v).replace(/[&<>"]/g, function (c) { return {"&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;"}[c]; }); }
  function won(n) { return Number(n || 0).toLocaleString(); }
  function mode() { return document.querySelector('input[name="mode"]:checked').value; }
  function key() { return mode() + "|" + (mode() === "ALL" ? "" : $("before").value); }
  function ready() { $("b_run").disabled = !(counted && counted === key() && $("confirm").value.trim() === SHOP); }
  [].forEach.call(document.querySelectorAll('input[name="mode"]'), function (r) { r.onchange = function () { counted = ""; $("cnt_t").innerHTML = ""; $("cnt_msg").textContent = ""; ready(); }; });
  $("before").onchange = function () { counted = ""; $("cnt_t").innerHTML = ""; ready(); };
  $("confirm").oninput = ready;
  $("b_cnt").onclick = function () {
    if (mode() === "DATE" && !$("before").value) { alert("날짜를 고르세요"); return; }
    $("cnt_msg").textContent = "세는 중...";
    fetch(CTX + "/admin/shop/purge/count.json?shop=" + encodeURIComponent(SHOP) + "&mode=" + mode() + "&before=" + encodeURIComponent($("before").value), {credentials: "same-origin"})
      .then(function (r) { return r.json(); }).then(function (j) {
        if (!j.ok) { $("cnt_msg").textContent = j.err; return; }
        counted = key();
        $("cnt_msg").textContent = "모두 " + won(j.tot) + "줄";
        $("cnt_t").innerHTML = j.rows.length ? '<table class="table table-sm mb-0" style="max-width:520px"><thead><tr><th>표</th><th class="text-end">지울 줄</th></tr></thead><tbody>' +
          j.rows.map(function (r) { return "<tr><td>" + esc(r.t) + '</td><td class="text-end">' + (r.n < 0 ? "?" : won(r.n)) + "</td></tr>"; }).join("") + "</tbody></table>" : '<div class="text-muted">지울 자료가 없습니다</div>';
        ready();
      });
  };
  $("b_run").onclick = function () {
    var m = mode(), msg = m === "ALL" ? "매장 " + SHOP + " 의 모든 자료와 매장번호를 지웁니다.\n되돌릴 수 없습니다. 지울까요?" : "매장 " + SHOP + " 의 " + $("before").value + " 이전 거래 자료를 지웁니다.\n되돌릴 수 없습니다. 지울까요?";
    if (!confirm(msg)) return;
    var b = new URLSearchParams();
    b.append("csrf", CSRF); b.append("shop", SHOP); b.append("mode", m); b.append("before", $("before").value); b.append("confirm", $("confirm").value.trim());
    $("b_run").disabled = true;
    fetch(CTX + "/admin/shop/purge/run", {method: "POST", body: b, credentials: "same-origin"}).then(function (r) { return r.json(); }).then(function (j) {
      if (!j.ok) { alert(j.err); ready(); return; }
      poll();
    });
  };
  function poll() {
    fetch(CTX + "/admin/shop/purge/status.json?shop=" + encodeURIComponent(SHOP), {credentials: "same-origin"}).then(function (r) { return r.json(); }).then(function (j) {
      if (j.none) return;
      var h = (j.run ? '<span class="spinner-border spinner-border-sm"></span> 지우는 중 : <b>' + esc(j.step) + "</b> · " : "") + "지운 줄 <b>" + won(j.done) + "</b>";
      if (j.err) h += '<div class="text-danger mt-1">멈춤 : ' + esc(j.err) + "</div>";
      if (j.log && j.log.length) h += '<ul class="mt-2 mb-0">' + j.log.map(function (l) { return "<li>" + esc(l) + "</li>"; }).join("") + "</ul>";
      if (!j.run && !j.err) h += '<div class="text-success mt-2 fw-bold">끝났습니다.' + (j.gone ? ' <a href="' + CTX + '/admin/shops">매장 목록으로</a>' : "") + "</div>";
      $("st").innerHTML = h;
      if (j.run) setTimeout(poll, 1500);
    });
  }
  poll();
})();
</script>
</c:otherwise></c:choose>
<%@ include file="include/admin_bottom.jspf" %>
