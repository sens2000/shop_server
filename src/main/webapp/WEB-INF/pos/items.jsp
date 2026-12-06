<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="신제품"/><c:set var="menu" value="items"/>
<%@ include file="include/admin_top.jspf" %>
<h2 class="h5 fw-bold mb-2">신제품 (본사 제품)</h2>
<p class="text-muted small mb-2">여기 넣은 제품은 매장 전송 프로그램이 30분마다 받아서, 매장에 없는 바코드는 새로 추가하고 있는 바코드는 이름 · 브랜드 · 분류만 고칩니다 (매장 설정 HQ_PRICE_YN = Y 면 가격도).</p>
<div class="d-flex gap-2 mb-2">
  <input id="q" class="form-control form-control-sm" style="width:260px" placeholder="바코드 · 제품명 · 중문명">
  <button class="btn btn-outline-primary btn-sm" id="find">찾기</button>
</div>
<div id="tbl"></div>
<form method="post" action="${ctx}/admin/items" class="card card-body mt-3">
  <input type="hidden" name="csrf" value="${fn:escapeXml(sessionScope.posCsrf)}">
  <h5>넣기 · 고치기 (엑셀에서 복사해 붙여넣기)</h5>
  <p class="text-muted small mb-2">한 줄에 한 제품, 칸 순서 : 바코드 | 제품명 | 중문명 | 브랜드코드 | 브랜드명 | 분류 | 판매가 | 정가 | 환급대상 | 판매 | 제조사<br>
    엑셀에서 그 순서대로 칸을 맞춘 뒤 복사해 붙여넣으면 됩니다 (탭으로 나뉨). 같은 바코드는 고침. 환급대상 · 판매는 Y / N (비우면 Y).</p>
  <textarea class="form-control mb-2" name="paste" rows="8" style="font-family:Consolas,monospace"
    placeholder="8801234000011&#9;수연 인삼 에센스 50ml&#9;秀妍人参精华&#9;SY&#9;수연&#9;에센스&#9;90000&#9;98000&#9;Y&#9;Y&#9;수연화장품"></textarea>
  <div><button class="btn btn-primary">저장</button></div>
</form>
<script>
  var t = new Tabulator("#tbl", Object.assign({}, TAB_DEF, {
    ajaxURL: CTX + "/admin/items.json", height: "420px",
    columns: [
      { title: "바코드", field: "item_cd" }, { title: "제품명", field: "item_nm", minWidth: 200 }, { title: "중문명", field: "item_cn" },
      { title: "브랜드코드", field: "brand_cd" }, { title: "브랜드명", field: "brand_nm" }, { title: "분류", field: "group_nm" },
      { title: "판매가", field: "price", hozAlign: "right", formatter: fmtWon }, { title: "정가", field: "list_price", hozAlign: "right", formatter: fmtWon },
      { title: "환급", field: "refund_yn", hozAlign: "center" }, { title: "판매", field: "sale_yn", hozAlign: "center" },
      { title: "제조사", field: "maker_nm" }, { title: "바뀐 때", field: "upd_dt" }
    ]
  }));
  function find() { t.setData(CTX + "/admin/items.json", { q: document.getElementById("q").value.trim() }); }
  document.getElementById("find").addEventListener("click", find);
  document.getElementById("q").addEventListener("keydown", function (e) { if (e.key === "Enter") find(); });
</script>
<%@ include file="include/admin_bottom.jspf" %>
