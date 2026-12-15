<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="매장"/><c:set var="menu" value="shops"/>
<%@ include file="include/admin_top.jspf" %>
<c:set var="no" value="${v.shop_no}"/>
<c:set var="csrfInput"><input type="hidden" name="csrf" value="${fn:escapeXml(sessionScope.posCsrf)}"></c:set>
<div class="d-flex justify-content-between align-items-center mb-3">
  <h2 class="h5 fw-bold m-0"><c:choose><c:when test="${isNew}">매장 등록</c:when><c:otherwise>${fn:escapeXml(no)} ${fn:escapeXml(v.shop_nm)}</c:otherwise></c:choose></h2>
  <a href="${ctx}/admin/shops">← 목록</a>
</div>
<div class="row g-3">
<div class="col-lg-6">
  <form method="post" action="${ctx}/admin/shop" class="card card-body">
    ${csrfInput}
    <h5>매장 · 사용 관리</h5>
    <div class="row g-2">
      <div class="col-4"><label class="form-label small text-muted">매장번호 (6자리)</label>
        <c:choose>
          <c:when test="${isNew}"><input class="form-control" name="no" maxlength="6" pattern="[0-9]{6}" required></c:when>
          <c:otherwise><input class="form-control" value="${fn:escapeXml(no)}" disabled><input type="hidden" name="no" value="${fn:escapeXml(no)}"></c:otherwise>
        </c:choose></div>
      <div class="col-8"><label class="form-label small text-muted">매장명</label><input class="form-control" name="shop_nm" maxlength="50" required value="${fn:escapeXml(v.shop_nm)}"></div>
      <div class="col-4"><label class="form-label small text-muted">상태</label>
        <select class="form-select" name="status">
          <option value="A"${v.status == 'A' ? ' selected' : ''}>정상</option>
          <option value="L"${v.status == 'L' ? ' selected' : ''}>판매 제한</option>
          <option value="S"${v.status == 'S' ? ' selected' : ''}>정지 (로그인 불가)</option>
        </select></div>
      <div class="col-4"><label class="form-label small text-muted">만료일 (비우면 무기한)</label><input class="form-control" type="date" name="expire_dt" value="${v.expire_dt}"></div>
      <div class="col-4"><label class="form-label small text-muted">포스 수</label><input class="form-control" type="number" name="max_pos" min="1" max="99" value="${v.max_pos}"></div>
      <div class="col-6"><label class="form-label small text-muted">오프라인 허용 일수</label><input class="form-control" type="number" name="grace_days" min="0" max="60" value="${v.grace_days}"></div>
      <div class="col-6"><label class="form-label small text-muted">미전송 허용 일수</label><input class="form-control" type="number" name="send_days" min="1" max="60" value="${v.send_days}"></div>
      <div class="col-4"><label class="form-label small text-muted">사업자번호</label><input class="form-control" name="biz_no" maxlength="12" value="${fn:escapeXml(v.biz_no)}"></div>
      <div class="col-4"><label class="form-label small text-muted">대표자</label><input class="form-control" name="ceo_nm" maxlength="30" value="${fn:escapeXml(v.ceo_nm)}"></div>
      <div class="col-4"><label class="form-label small text-muted">전화</label><input class="form-control" name="tel" maxlength="20" value="${fn:escapeXml(v.tel)}"></div>
      <div class="col-4 d-flex align-items-end"><div class="form-check mb-2">
        <input class="form-check-input" type="checkbox" name="om_yn" value="Y" id="om_yn" ${v.om_yn == 'Y' ? 'checked' : ''}>
        <label class="form-check-label" for="om_yn">쇼핑몰 주문관리 (본사 통계 메뉴)</label></div></div>
      <div class="col-12"><label class="form-label small text-muted">POS 로그인 안내 (매장에 보임)</label><input class="form-control" name="notice" maxlength="200" value="${fn:escapeXml(v.notice)}"></div>
      <div class="col-12"><label class="form-label small text-muted">본사 메모 (매장에 안 보임)</label><textarea class="form-control" name="memo" rows="3" maxlength="500">${fn:escapeXml(v.memo)}</textarea></div>
    </div>
    <div class="mt-3"><button class="btn btn-primary">저장</button></div>
  </form>
</div>

<c:if test="${not isNew}">
<div class="col-lg-6">
  <div class="card card-body mb-3">
    <h5>매장 인증키</h5>
    <div><span class="key">${fn:escapeXml(v.api_key)}</span></div>
    <p class="text-muted small mt-2 mb-2">숫자 6자리. POS [포스 설정] → [매장 정보] 의 '매장 인증키' 에 넣습니다 (전화로 불러 줘도 됩니다). 새로 만들면 예전 키는 바로 못 씁니다. POS 가 10분 안에 10번 틀리면 그 매장은 10분 동안 막힙니다.</p>
    <form method="post" action="${ctx}/admin/shop/key" onsubmit="return confirm('인증키를 새로 만들까요? 매장 POS 에 새 키를 다시 넣어야 합니다.')">
      ${csrfInput}<input type="hidden" name="no" value="${fn:escapeXml(no)}">
      <button class="btn btn-outline-secondary btn-sm">인증키 새로 만들기</button>
    </form>
  </div>

  <div class="card card-body mb-3">
    <h5>수동 승인 코드</h5>
    <p class="text-muted small mb-2">매장 인터넷이 안 될 때, 만든 코드를 전화로 불러 주면 그 날짜까지 POS 를 쓸 수 있습니다 (최대 60일). 인터넷이 다시 되면 서버 확인 결과로 바뀝니다.</p>
    <c:if test="${not empty mcode}">
      <div><span class="key">${fn:escapeXml(mcode)}</span></div>
      <p class="text-muted small">${mcodeUntil} 까지 · 매장 ${fn:escapeXml(no)} 전용</p>
    </c:if>
    <form method="get" action="${ctx}/admin/shop" class="d-flex gap-2 align-items-center">
      <input type="hidden" name="no" value="${fn:escapeXml(no)}">
      <input class="form-control form-control-sm" style="width:90px" type="number" name="mdays" min="1" max="60" value="7"> 일 동안
      <button class="btn btn-outline-primary btn-sm">승인 코드 만들기</button>
    </form>
  </div>

  <c:if test="${not empty mbase}">
  <div class="card card-body mb-3">
    <h5>휴대폰 연결 (모바일 장바구니 · 재고조사)</h5>
    <div class="d-flex gap-3 align-items-center">
      <div id="mbqr" style="width:150px;height:150px;flex:0 0 auto"></div>
      <div>
        <div class="key" style="font-size:13px">${fn:escapeXml(mbase)}</div>
        <p class="text-muted small mt-2 mb-0">직원 휴대폰으로 이 주소를 열고 (QR 은 주소만 들어 있어 모든 매장 공용),
          POS [휴대폰 연결] 에서 받은 <b>숫자 6자리 연결 코드</b>를 넣으면 연결됩니다. 코드는 5분 동안 한 번만 쓸 수 있습니다.</p>
      </div>
    </div>
    <script src="${ctx}/resources/js/qrcode.js"></script>
    <script>(function () { var q = qrcode(0, "M"); q.addData(${mbaseJson}); q.make(); document.getElementById("mbqr").innerHTML = q.createSvgTag({ cellSize: 4, margin: 2 }); })();</script>
    <table class="table table-sm mt-3 mb-2">
      <thead><tr><th>번호</th><th>휴대폰 이름</th><th>코드 받은 POS</th><th>연결</th><th>마지막 사용</th><th>IP</th><th class="no-print"></th></tr></thead>
      <tbody>
      <c:forEach var="d" items="${mdevs}">
        <tr><td>${d.dev_id}</td><td>${fn:escapeXml(d.dev_nm)}</td><td>${fn:escapeXml(d.pos_no)}</td><td>${d.pair_dt}</td><td>${d.last_dt}</td><td>${fn:escapeXml(d.last_ip)}</td>
          <td class="no-print"><form method="post" action="${ctx}/admin/shop/mdev_off" onsubmit="return confirm('이 휴대폰 연결을 끊을까요?')">
            ${csrfInput}<input type="hidden" name="no" value="${fn:escapeXml(no)}"><input type="hidden" name="dev" value="${d.dev_id}">
            <button class="btn btn-outline-danger btn-sm py-0">끊기</button></form></td></tr>
      </c:forEach>
      <c:if test="${empty mdevs}"><tr><td colspan="7" class="text-muted">연결된 휴대폰이 없습니다.</td></tr></c:if>
      </tbody>
    </table>
    <c:if test="${not empty mdevs}">
      <form method="post" action="${ctx}/admin/shop/mdev_off" class="no-print" onsubmit="return confirm('이 매장 휴대폰 연결을 모두 끊을까요?')">
        ${csrfInput}<input type="hidden" name="no" value="${fn:escapeXml(no)}"><input type="hidden" name="dev" value="0">
        <button class="btn btn-outline-danger btn-sm">모두 끊기</button>
      </form>
    </c:if>
  </div>
  </c:if>

  <div class="card card-body mb-3">
    <h5>매장 QR (예전 방식)</h5>
    <c:choose>
      <c:when test="${empty murl}">
        <p class="text-muted small">쓰지 않아도 됩니다 (위 연결 코드 방식 권장). 키를 만들면 매장 전용 QR 이 나오고, QR 을 찍은 휴대폰은 코드 없이 바로 연결됩니다.</p>
      </c:when>
      <c:otherwise>
        <div class="d-flex gap-3 align-items-center">
          <div id="mqr" style="width:180px;height:180px;flex:0 0 auto"></div>
          <div>
            <div class="key" style="font-size:13px">${fn:escapeXml(murl)}</div>
            <p class="text-muted small mt-2 mb-2">직원 휴대폰 카메라로 QR 을 찍어 열고 [홈 화면에 추가] 하면 앱처럼 씁니다. 한 번 열면 휴대폰이 기억합니다.</p>
            <button type="button" class="btn btn-outline-secondary btn-sm no-print" onclick="window.print()">QR 인쇄</button>
          </div>
        </div>
        <script src="${ctx}/resources/js/qrcode.js"></script>
        <script>(function () { var q = qrcode(0, "M"); q.addData(${murlJson}); q.make(); document.getElementById("mqr").innerHTML = q.createSvgTag({ cellSize: 4, margin: 2 }); })();</script>
      </c:otherwise>
    </c:choose>
    <div class="d-flex gap-2 mt-2 no-print">
      <form method="post" action="${ctx}/admin/shop/mkey" onsubmit="return confirm('${empty murl ? '모바일 키를 만들까요?' : '모바일 키를 새로 만들까요? 지금 쓰는 휴대폰은 모두 QR 을 다시 찍어야 합니다.'}')">
        ${csrfInput}<input type="hidden" name="no" value="${fn:escapeXml(no)}">
        <button class="btn btn-outline-primary btn-sm">${empty murl ? '모바일 키 만들기' : '모바일 키 새로 만들기'}</button>
      </form>
      <c:if test="${not empty murl}">
        <form method="post" action="${ctx}/admin/shop/mkey" onsubmit="return confirm('모바일 장바구니를 끌까요? 휴대폰에서 더 이상 열리지 않습니다.')">
          ${csrfInput}<input type="hidden" name="no" value="${fn:escapeXml(no)}"><input type="hidden" name="off" value="1">
          <button class="btn btn-outline-danger btn-sm">모바일 끄기</button>
        </form>
      </c:if>
    </div>
  </div>

  <div class="card card-body mb-3">
    <h5>상태</h5>
    <div class="small">
      마지막 확인 <b>${fn:replace(v.last_lic_dt, 'T', ' ')}</b> (${fn:escapeXml(v.last_ip)}, 버전 ${fn:escapeXml(v.app_ver)})<br>
      마지막 매출 수신 <b>${fn:replace(v.last_send_dt, 'T', ' ')}</b>
    </div>
    <a class="btn btn-outline-dark btn-sm mt-2" style="width:max-content" href="${ctx}/admin/report?type=daily&shop=${fn:escapeXml(no)}">이 매장 매출 보기</a>
    <a class="btn btn-outline-danger btn-sm mt-2" style="width:max-content" href="${ctx}/admin/shop/purge?shop=${fn:escapeXml(no)}">자료 삭제 (날짜 이전 · 전체)</a>
  </div>
</div>

<div class="col-12">
  <div class="card card-body">
    <h5>포스</h5>
    <table class="table table-sm align-middle mb-1">
      <thead><tr><th>포스</th><th>PC</th><th>처음</th><th>마지막</th><th>버전</th><th>사용</th></tr></thead>
      <tbody>
      <c:forEach var="d" items="${devices}">
        <tr>
          <td>${fn:escapeXml(d.pos_no)}</td><td>${fn:escapeXml(d.pc_nm)}</td>
          <td>${fn:replace(d.first_dt, 'T', ' ')}</td><td>${fn:replace(d.last_dt, 'T', ' ')}</td><td>${fn:escapeXml(d.app_ver)}</td>
          <td>
            <form method="post" action="${ctx}/admin/device" class="d-inline">
              ${csrfInput}<input type="hidden" name="no" value="${fn:escapeXml(no)}"><input type="hidden" name="pos" value="${fn:escapeXml(d.pos_no)}">
              <input type="hidden" name="use" value="${d.use_yn == 'Y' ? 'N' : 'Y'}">
              <button class="btn btn-sm ${d.use_yn == 'Y' ? 'btn-outline-secondary' : 'btn-outline-success'}">${d.use_yn == 'Y' ? '사용 중 → 빼기' : '빠짐 → 다시 사용'}</button>
            </form>
          </td>
        </tr>
      </c:forEach>
      <c:if test="${empty devices}"><tr><td colspan="6" class="text-muted text-center">아직 접속한 포스가 없습니다</td></tr></c:if>
      </tbody>
    </table>
    <p class="text-muted small m-0">PC 를 바꾸면 예전 포스를 '빼기' 해야 포스 수에 맞게 새 PC 가 등록됩니다.</p>
  </div>
</div>
</c:if>
</div>
<%@ include file="include/admin_bottom.jspf" %>
