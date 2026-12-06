<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="네일 · 미용 보고서"/><c:set var="menu" value="nail"/>
<%@ include file="include/admin_top.jspf" %>
<h2 class="h5 fw-bold mb-2">네일 · 미용 보고서</h2>
<c:if test="${not ready}">
  <div class="alert alert-warning py-2">본사 DB 에 네일 표가 없습니다. <b>sql/add_nail.sql</b> · <b>add_nail2.sql</b> · <b>add_hair.sql</b> 을 실행하세요 (실행 뒤 POS 가 보내는 자료부터 쌓임).</div>
</c:if>
<ul class="nav nav-pills mb-2">
  <li class="nav-item"><a class="nav-link py-1${view == 'shop' ? ' active' : ''}" href="${ctx}/admin/nail?view=shop&from=${from}&to=${to}&shop=${fn:escapeXml(shop)}">매장별</a></li>
  <li class="nav-item"><a class="nav-link py-1${view == 'staff' ? ' active' : ''}" href="${ctx}/admin/nail?view=staff&from=${from}&to=${to}&shop=${fn:escapeXml(shop)}">디자이너 · 인센티브</a></li>
  <li class="nav-item"><a class="nav-link py-1${view == 'menu' ? ' active' : ''}" href="${ctx}/admin/nail?view=menu&from=${from}&to=${to}&shop=${fn:escapeXml(shop)}">메뉴별</a></li>
  <li class="nav-item"><a class="nav-link py-1${view == 'retouch' ? ' active' : ''}" href="${ctx}/admin/nail?view=retouch&from=${from}&to=${to}&shop=${fn:escapeXml(shop)}">리터치 주기</a></li>
</ul>
<form class="d-flex flex-wrap gap-2 align-items-center mb-2" method="get" action="${ctx}/admin/nail">
  <input type="hidden" name="view" value="${fn:escapeXml(view)}">
  <c:if test="${view != 'retouch'}">
    <input class="form-control form-control-sm" style="width:150px" type="date" name="from" value="${from}"> ~
  </c:if>
  <c:if test="${view == 'retouch'}"><input type="hidden" name="from" value="${from}"><span class="small text-muted">기준일</span></c:if>
  <input class="form-control form-control-sm" style="width:150px" type="date" name="to" value="${to}">
  <select class="form-select form-select-sm" style="width:220px" name="shop">
    <option value="">전체 네일 · 미용 매장</option>
    <c:forEach var="s" items="${shops}">
      <option value="${fn:escapeXml(s.shop_no)}"${s.shop_no == shop ? ' selected' : ''}>${fn:escapeXml(s.shop_no)} ${fn:escapeXml(s.shop_nm)}</option>
    </c:forEach>
  </select>
  <button class="btn btn-primary btn-sm">조회</button>
  <button type="button" class="btn btn-outline-success btn-sm" id="xls">엑셀(CSV) 받기</button>
  <span class="text-muted small ms-2" id="cnt"></span>
</form>
<div id="head" class="small text-muted mb-1"></div>
<div id="tbl"></div>
<script>
  var VIEW = "${fn:escapeXml(view)}";
  var P = new URLSearchParams({ from: "${from}", to: "${to}", shop: "${fn:escapeXml(shop)}" });
  var tbl = null;
  function get(u) { return fetch(CTX + u + "?" + P.toString()).then(function (r) { return r.json(); }); }
  function num(t, f, extra) { return Object.assign({ title: t, field: f, hozAlign: "right", formatter: fmtWon, sorter: "number", bottomCalc: "sum", bottomCalcFormatter: fmtWon }, extra || {}); }
  function pct(t, f) { return { title: t, field: f, hozAlign: "right", sorter: "number", formatter: function (c) { var v = c.getValue(); return v ? v + "%" : ""; } }; }
  function make(rows, cols, extra) {
    tbl = new Tabulator("#tbl", Object.assign({}, TAB_DEF, { data: rows, height: "calc(100vh - 240px)", columns: cols }, extra || {}));
  }

  if (VIEW === "shop") get("/admin/nail/shop.json").then(function (j) {
    document.getElementById("cnt").textContent = j.rows.length + " 매장";
    document.getElementById("head").textContent = "시술 · 옵션 · 제품 매출은 취소를 뺀 순매출, 방문 · 손님은 취소 안 된 시술 영수증 기준.  새 손님 = 기간 전에 네일 방문이 없던 회원";
    make(j.rows, [
      { title: "매장", field: "shop_no", bottomCalc: function () { return "합계"; } }, { title: "매장명", field: "shop_nm" },
      num("시술 매출", "svc_amt"), num("옵션 매출", "opt_amt"), num("네일 합계", "nail_amt", { cssClass: "fw-bold" }),
      num("같이 산 제품", "prod_amt"), num("방문", "visits"), num("객단가", "per", { bottomCalc: false }),
      num("손님", "mems"), num("새 손님", "new_mems"), num("다시 온 손님", "re_mems"), num("휴대폰 사진", "photos")
    ]);
  });

  if (VIEW === "staff") get("/admin/nail/staff.json").then(function (j) {
    document.getElementById("cnt").textContent = j.rows.length + " 명";
    document.getElementById("head").textContent = "시술 인센티브 = 메뉴 고정 금액 × 수량 (없으면 시술 매출 × (디자이너 시술 % + 지명이면 지명 추가 %p)),  제품 = 시술 영수증에 같이 담은 제품 × 제품 %.  매장 POS 의 디자이너 인센티브와 같은 계산";
    make(j.rows, [
      { title: "매장", field: "shop_no", bottomCalc: function () { return "합계"; } }, { title: "매장명", field: "shop_nm" },
      { title: "디자이너", field: "staff_nm" }, num("시술 건수", "cnt"), num("지명", "nom_cnt"),
      num("시술 매출", "svc_amt"), { title: "시술 %", field: "svc_rate", hozAlign: "right" }, num("시술 인센", "svc_inc"),
      num("제품 매출", "prod_amt"), { title: "제품 %", field: "prod_rate", hozAlign: "right" }, num("제품 인센", "prod_inc"),
      num("인센티브 합계", "tot", { cssClass: "fw-bold text-primary" }), num("기본급", "base_pay"),
      num("지급 (큰 쪽)", "pay", { cssClass: "fw-bold" })
    ], { groupBy: P.get("shop") ? false : "shop_nm" });
  });

  if (VIEW === "menu") get("/admin/nail/menu.json").then(function (j) {
    document.getElementById("cnt").textContent = j.rows.length + " 메뉴";
    document.getElementById("head").textContent = "매장마다 코드가 달라 이름으로 묶었습니다";
    make(j.rows, [
      { title: "구분", field: "kind", hozAlign: "center", bottomCalc: function () { return "합계"; } }, { title: "분류", field: "cat", hozAlign: "center" },
      { title: "시술 · 옵션", field: "item_nm" }, num("수량", "qty"), num("매출", "amt", { cssClass: "fw-bold" }),
      num("평균 단가", "avg_price", { bottomCalc: false }), { title: "매장 수", field: "shops", hozAlign: "right" }
    ]);
  });

  if (VIEW === "retouch") get("/admin/nail/retouch.json").then(function (j) {
    document.getElementById("cnt").textContent = j.rows.length + " 매장";
    document.getElementById("head").textContent = j.from + " ~ " + j.to + " (1년) 회원 네일 방문 사이 날수.  리터치 때 = 마지막 방문 뒤 21 ~ 45일 지난 손님 (매장 POS [리터치 손님] 에서 연락)";
    var cols = [
      { title: "매장", field: "shop_no", bottomCalc: function () { return "합계"; } }, { title: "매장명", field: "shop_nm" },
      num("손님", "mems"), num("다시 온 손님", "repeat"), pct("재방문율", "repeat_rate"),
      num("평균 주기(일)", "avg_gap", { bottomCalc: false, cssClass: "fw-bold" }), num("중간값(일)", "med_gap", { bottomCalc: false }),
      num("리터치 때 손님", "due", { cssClass: "fw-bold text-danger" })
    ];
    j.buckets.forEach(function (b, i) { cols.push(num(b, "b" + i)); });
    make(j.rows, cols);
  });

  document.getElementById("xls").addEventListener("click", function () {
    if (tbl) tbl.download("csv", "네일미용_" + VIEW + "_" + P.get("from") + "_" + P.get("to") + ".csv", { bom: true });
  });
</script>
<%@ include file="include/admin_bottom.jspf" %>
