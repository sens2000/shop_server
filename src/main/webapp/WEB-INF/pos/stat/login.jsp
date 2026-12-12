<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="theme-color" content="#0F2747">
<meta name="robots" content="noindex">
<title>로그인 - SHOP2026 본사 통계</title>
<link rel="stylesheet" href="${ctx}/resources/stat/stat.css?v=20261130">
</head>
<body>
<div class="login">
  <div class="l">
    <div style="display:flex;align-items:center;gap:12px">
      <svg width="40" height="40" viewBox="0 0 40 40" aria-hidden="true"><rect width="40" height="40" rx="10" fill="#1E5AA8"/><path d="M28 12H16a4 4 0 0 0 0 8h8a4 4 0 0 1 0 8H12" stroke="#5EEAD4" stroke-width="3.5" fill="none" stroke-linecap="round"/></svg>
      <div><b style="font-size:18px;letter-spacing:1px">SHOP2026</b><div style="font-size:13px;color:#8EA3C0">본사 통계</div></div>
    </div>
    <div>
      <h1>매장 통계를<br>한 곳에서</h1>
      <p class="hide-m">매출 · 매입 · 재고 · 회원 · 카드 승인을 매장별로, 그룹은 묶인 매장을 합계와 매장별로 봅니다.<br>휴대폰에서도 같은 주소로 열립니다.</p>
    </div>
    <span class="hide-m" style="font-size:13px;color:#6F86A6">센스정보통신 · 02-3281-5091</span>
  </div>
  <div class="r">
    <form method="post" action="${ctx}/stat/login" autocomplete="on">
      <div class="seg" role="tablist">
        <button type="button" id="t_s" class="${kind == 'G' ? '' : 'on'}" onclick="pick('S')">매장 아이디</button>
        <button type="button" id="t_g" class="${kind == 'G' ? 'on' : ''}" onclick="pick('G')">그룹 아이디</button>
      </div>
      <input type="hidden" name="kind" id="kind" value="${kind == 'G' ? 'G' : 'S'}">
      <input type="hidden" name="next" value="${fn:escapeXml(next)}">
      <div class="note" id="hint">${kind == 'G' ? '그룹 아이디 : 그룹에 묶인 여러 매장을 합계 · 매장별로 봅니다.' : '매장 아이디 : 내 매장 자료만 봅니다 (예: 매장번호 000123).'}</div>
      <c:if test="${not empty err}"><div class="err">${fn:escapeXml(err)}</div></c:if>
      <label class="fl">아이디<input class="in" type="text" name="id" id="id" value="${fn:escapeXml(id)}" placeholder="${kind == 'G' ? '그룹 아이디' : '매장 아이디'}" autocomplete="username" required autofocus></label>
      <label class="fl">비밀번호<input class="in" type="password" name="pw" autocomplete="current-password" required></label>
      <label class="chk"><input type="checkbox" name="keep" value="Y" style="width:18px;height:18px"> 로그인 유지 (이 기기, 30일)</label>
      <button type="submit" class="btn pri" style="height:50px;font-size:17px">로그인</button>
      <span class="note" style="text-align:center">비밀번호를 잊으면 본사에 초기화를 요청하세요.</span>
      <span class="note" style="text-align:center">휴대폰에서 로그인하면 스마트폰 매출관리 화면으로 열립니다.</span>
    </form>
  </div>
</div>
<script>
function pick(k) {
  document.getElementById("kind").value = k;
  document.getElementById("t_s").className = k === "S" ? "on" : "";
  document.getElementById("t_g").className = k === "G" ? "on" : "";
  document.getElementById("hint").textContent = k === "S" ? "매장 아이디 : 내 매장 자료만 봅니다 (예: 매장번호 000123)." : "그룹 아이디 : 그룹에 묶인 여러 매장을 합계 · 매장별로 봅니다.";
  document.getElementById("id").placeholder = k === "S" ? "매장 아이디" : "그룹 아이디";
}
</script>
</body>
</html>
