<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/top.jspf" %>
<h4 class="mb-3">본사 통계 설정</h4>
<c:choose>
<c:when test="${!ready}">
  <div class="alert alert-warning">통계 표가 없습니다. MySQL sens_pos 에 <b>sql/add_stat.sql</b> 을 먼저 실행해 주세요.</div>
</c:when>
<c:otherwise>
<div class="row g-3">
  <div class="col-lg-6">
    <div class="card"><div class="card-body">
      <h5>통계 자료 다시 만들기</h5>
      <p class="text-muted small mb-2">매장에서 받아 둔 자료 (회원 · 상품 · 재고 · 매입 · 카드 승인) 로 통계 표를 다시 채웁니다. 처음 설치할 때 한 번, 자료가 이상할 때 누르세요. 매장이 많으면 몇 분 걸립니다.</p>
      <p class="small">지금 : 회원 <b>${memCnt}</b> · 카드 승인 <b>${cardCnt}</b> · 아이디 <b>${userCnt}</b> (본사 ${hqCnt})</p>
      <form method="post" action="${ctx}/admin/stat/rebuild" onsubmit="this.querySelector('button').disabled=true;this.querySelector('button').textContent='만드는 중...';">
        <input type="hidden" name="csrf" value="${sessionScope.posCsrf}">
        <button class="btn btn-primary">통계 자료 다시 만들기</button>
      </form>
    </div></div>
  </div>
  <div class="col-lg-6">
    <div class="card"><div class="card-body">
      <h5>본사 아이디 만들기 · 비밀번호 다시 정하기</h5>
      <p class="text-muted small mb-2">본사 아이디로 <a href="${ctx}/stat/login" target="_blank">/stat/login</a> 에 로그인하면 [계정 관리] 에서 매장 · 그룹 아이디를 만듭니다. 같은 아이디를 다시 넣으면 비밀번호를 바꿉니다.</p>
      <form method="post" action="${ctx}/admin/stat/hq" class="row g-2" autocomplete="off">
        <input type="hidden" name="csrf" value="${sessionScope.posCsrf}">
        <div class="col-sm-4"><input class="form-control" name="id" placeholder="아이디 (예: sens_admin)" required></div>
        <div class="col-sm-4"><input class="form-control" name="nm" placeholder="이름" value="센스정보통신"></div>
        <div class="col-sm-4"><input class="form-control" type="password" name="pw" placeholder="비밀번호 8자 이상" autocomplete="new-password" required></div>
        <div class="col-12"><button class="btn btn-dark">저장</button></div>
      </form>
    </div></div>
  </div>
  <div class="col-12">
    <div class="card"><div class="card-body small">
      <h5>알림톡 · 문자 발송</h5>
      지금 발송 방식 : <b>${fn:escapeXml(provider)}</b>
      <c:if test="${provider == 'TEST'}"> — 시험 모드 (실제로 보내지 않고 성공으로 기록). 발송 업체를 정하면 server.properties 의 msg.provider 를 바꾸고 업체 연결 코드를 넣습니다.</c:if>
    </div></div>
  </div>
</div>
</c:otherwise>
</c:choose>
<%@ include file="include/bottom.jspf" %>
