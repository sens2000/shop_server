<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<div class="panel" style="max-width:480px">
  <c:if test="${must}"><div class="alert blue">처음 로그인했거나 비밀번호가 초기화됐습니다. 새 비밀번호로 바꿔 주세요.</div></c:if>
  <c:if test="${not empty err}"><div class="err">${fn:escapeXml(err)}</div></c:if>
  <form method="post" action="${ctx}/stat/pw" style="display:flex;flex-direction:column;gap:14px">
    <input type="hidden" name="csrf" value="${csrf}">
    <label class="fl">지금 비밀번호<input class="in" type="password" name="old" autocomplete="current-password" required></label>
    <label class="fl">새 비밀번호 (8자 이상, 영문 · 숫자 섞기)<input class="in" type="password" name="pw1" autocomplete="new-password" minlength="8" required></label>
    <label class="fl">새 비밀번호 한 번 더<input class="in" type="password" name="pw2" autocomplete="new-password" minlength="8" required></label>
    <button type="submit" class="btn pri">바꾸기</button>
  </form>
  <span class="note">비밀번호는 서버에 암호화해서 저장합니다. 5번 틀리면 10분 동안 잠깁니다.</span>
</div>
<%@ include file="include/stat_bottom.jspf" %>
