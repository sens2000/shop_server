<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="매장 관리"/><c:set var="menu" value="shops"/>
<%@ include file="include/admin_top.jspf" %>
<div class="d-flex justify-content-between align-items-center mb-2">
  <h2 class="h5 fw-bold m-0">매장 · 사용 관리</h2>
  <div>
    <input id="q" class="form-control form-control-sm d-inline-block" style="width:200px" placeholder="매장번호 · 매장명">
    <a class="btn btn-primary btn-sm" href="${ctx}/admin/shop">+ 매장 등록</a>
  </div>
</div>
<div id="tbl"></div>
<p class="text-muted small mt-2">줄을 누르면 매장 상세 (상태 · 만료일 · 포스 수 · 인증키 · 수동 승인 코드 · 모바일 장바구니 · 쇼핑몰 주문관리).  대사 불일치 = 최근 7일 POS 와 서버 합계가 달랐던 날 수.</p>
<script>
  function fmtSt(cell) {
    var r = cell.getRow().getData();
    if (r.status === "S") return '<span class="badge text-bg-danger">정지</span>';
    if (r.status === "L") return '<span class="badge text-bg-warning">판매 제한</span>';
    if (r.expired) return '<span class="badge text-bg-warning">만료</span>';
    return '<span class="badge text-bg-success">정상</span>';
  }
  var t = new Tabulator("#tbl", Object.assign({}, TAB_DEF, {
    ajaxURL: CTX + "/admin/shops.json", height: "calc(100vh - 170px)",
    columns: [
      { title: "매장번호", field: "shop_no", width: 90 },
      { title: "매장명", field: "shop_nm", minWidth: 160 },
      { title: "상태", field: "status", formatter: fmtSt, hozAlign: "center" },
      { title: "만료일", field: "expire_dt", formatter: function (c) { return c.getValue() ? esc(c.getValue()) : "무기한"; } },
      { title: "포스", field: "pos_used", hozAlign: "right", formatter: function (c) { var r = c.getRow().getData(); return r.pos_used + " / " + r.max_pos; } },
      { title: "모바일", field: "mobile_yn", hozAlign: "center", formatter: function (c) { return c.getValue() === "Y" ? "사용" : '<span class="text-muted">-</span>'; } },
      { title: "AI", field: "ai_yn", hozAlign: "center", formatter: function (c) { return c.getValue() === "Y" ? "사용" : '<span class="text-muted">-</span>'; } },
      { title: "쇼핑몰", field: "om_yn", hozAlign: "center", formatter: function (c) { return c.getValue() === "Y" ? "사용" : '<span class="text-muted">-</span>'; } },
      { title: "버전", field: "app_ver" },
      { title: "마지막 확인", field: "last_lic_dt", formatter: fmtAgo },
      { title: "마지막 매출 수신", field: "last_send_dt", formatter: fmtAgo },
      { title: "대사 불일치", field: "bad7", hozAlign: "right", formatter: function (c) { return c.getValue() > 0 ? '<b class="text-danger">' + c.getValue() + '</b>' : "0"; } },
      { title: "오늘 매출", field: "today_amt", hozAlign: "right", formatter: fmtWon, bottomCalc: "sum", bottomCalcFormatter: fmtWon }
    ]
  }));
  t.on("rowClick", function (e, row) { location.href = CTX + "/admin/shop?no=" + encodeURIComponent(row.getData().shop_no); });
  document.getElementById("q").addEventListener("input", function () {
    var v = this.value.trim();
    if (!v) t.clearFilter(); else t.setFilter(function (d) { return (d.shop_no + " " + d.shop_nm).indexOf(v) >= 0; });
  });
</script>
<%@ include file="include/admin_bottom.jspf" %>
