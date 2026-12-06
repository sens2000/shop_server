<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="DB 크기"/><c:set var="menu" value="dbsize"/>
<%@ include file="include/admin_top.jspf" %>
<style>
  .kpi { border: 1px solid #e5e7eb; border-radius: 10px; padding: 12px 16px; background: #fff; }
  .kpi .v { font-size: 1.5rem; font-weight: 700; }
  .kpi .l { font-size: .8rem; color: #6b7280; }
  #chart rect { fill: #3b82f6; }
  #chart text { font-size: 10px; fill: #6b7280; }
</style>
<div class="d-flex align-items-center mb-2 gap-2 flex-wrap">
  <h2 class="h5 fw-bold mb-0 me-3">DB 크기 · 자동 정리</h2>
  <button class="btn btn-sm btn-outline-primary" onclick="run('size')">지금 크기 기록</button>
  <button class="btn btn-sm btn-outline-danger" onclick="run('purge')">지금 정리</button>
  <button class="btn btn-sm btn-outline-secondary" onclick="run('optimize')" title="지운 만큼 디스크 공간을 돌려받음. 표가 크면 몇 분 이상, 그동안 매장 전송이 느려질 수 있음">sync_row 공간 회수</button>
  <span id="state" class="small text-danger"></span>
</div>
<div id="err" class="alert alert-warning py-2 d-none"></div>
<div class="row g-2 mb-3">
  <div class="col-md-3"><div class="kpi"><div class="l">DB 전체</div><div class="v" id="k_tot">-</div></div></div>
  <div class="col-md-3"><div class="kpi"><div class="l" id="k_grow_l">30일 증가</div><div class="v" id="k_grow">-</div></div></div>
  <div class="col-md-6"><div class="kpi"><div class="l">자동 정리 (보관 기간, 0 = 정리 안 함)</div><div class="small mt-1" id="k_conf">-</div></div></div>
</div>
<div class="kpi mb-3"><div class="l mb-1">최근 60일 DB 전체 크기 (MB, 날마다 기록)</div><svg id="chart" width="100%" height="120"></svg></div>
<div class="row g-3">
  <div class="col-lg-7">
    <h3 class="h6 fw-bold">표별 크기 (지금)</h3>
    <div id="t_tbl"></div>
  </div>
  <div class="col-lg-5">
    <h3 class="h6 fw-bold">매장별 매장 자료 (sync_row, 마지막 기록 <span id="snap"></span>)</h3>
    <div id="t_shop"></div>
    <h3 class="h6 fw-bold mt-3">정리 · 기록 내역</h3>
    <div id="t_log"></div>
  </div>
</div>
<p class="text-muted small mt-3">
  줄 수는 InnoDB 추정값입니다. 매출 (sale_*) · 매장의 살아 있는 자료 · 통계 표 · 사진은 지우지 않습니다.
  보관 기간은 <code>C:/sens-pos/server.properties</code> 의 <code>db.purge.*</code> 로 바꾸고 톰캣을 다시 시작합니다.
</p>
<script>
  var CSRF = "${fn:escapeXml(sessionScope.posCsrf)}";
  function n(v) { return v == null ? "-" : Number(v).toLocaleString("ko-KR"); }
  function mb(v) { v = Number(v || 0); return v >= 1024 ? (v / 1024).toFixed(2) + " GB" : v.toFixed(1) + " MB"; }
  function fmtN(c) { return n(c.getValue()); }
  function fmtMb(c) { var v = c.getValue(); return v == null ? "-" : Number(v).toLocaleString("ko-KR", { maximumFractionDigits: 1 }); }
  function fmtGrow(c) {
    var v = c.getValue(); if (v == null) return '<span class="text-muted">-</span>';
    v = Number(v); var s = (v > 0 ? "+" : "") + v.toLocaleString("ko-KR", { maximumFractionDigits: 1 });
    return v > 0 ? '<span class="text-danger">' + s + "</span>" : s;
  }
  var tt, ts, tl;
  function load() {
    fetch(CTX + "/admin/dbsize.json").then(function (r) { return r.json(); }).then(function (j) {
      var e = document.getElementById("err");
      if (j.err) { e.textContent = j.err; e.classList.remove("d-none"); } else e.classList.add("d-none");
      document.getElementById("k_tot").textContent = mb(j.total_mb);
      document.getElementById("k_grow_l").textContent = j.base_dt ? "증가 (" + j.base_dt + " 부터)" : "30일 증가 (기록 없음)";
      document.getElementById("k_grow").innerHTML = j.grow_mb == null ? "-" : (j.grow_mb > 0 ? "+" : "") + mb(j.grow_mb);
      var c = j.conf;
      document.getElementById("k_conf").innerHTML = (c.job === "Y" ? "매일 " + c.time + " 자동" : "<b>자동 꺼짐</b> (버튼으로만)") +
        " · 지움 표시 줄 " + c.sync_del_days + "일 · 문자 받는 사람 " + c.msg_days + "일 · 작업 기록 " + c.log_days + "일 · 모바일 " + c.mobile_days + "일";
      document.getElementById("state").textContent = j.busy ? "작업 중 : " + j.state : "";
      chart(j.days || []);
      var sn = (j.shops && j.shops.length) ? j.shops[0].snap_dt : "없음";
      document.getElementById("snap").textContent = sn;
      var cols = [{ title: "표", field: "tbl" }, { title: "줄 수", field: "rows_cnt", hozAlign: "right", formatter: fmtN },
        { title: "합계 MB", field: "mb", hozAlign: "right", formatter: fmtMb }, { title: "데이터", field: "data_mb", hozAlign: "right", formatter: fmtMb },
        { title: "인덱스", field: "index_mb", hozAlign: "right", formatter: fmtMb }, { title: "빈 공간", field: "free_mb", hozAlign: "right", formatter: fmtMb },
        { title: "증가 MB", field: "grow_mb", hozAlign: "right", formatter: fmtGrow }, { title: "증가 줄", field: "grow_rows", hozAlign: "right", formatter: fmtGrow }];
      if (tt) tt.setData(j.tables); else tt = new Tabulator("#t_tbl", Object.assign({}, TAB_DEF, { data: j.tables, columns: cols, height: "560px" }));
      var sc = [{ title: "매장", field: "shop_no" }, { title: "매장명", field: "shop_nm" }, { title: "살아 있는 줄", field: "rows_cnt", hozAlign: "right", formatter: fmtN },
        { title: "지움 표시 줄", field: "del_cnt", hozAlign: "right", formatter: fmtN }];
      if (ts) ts.setData(j.shops || []); else ts = new Tabulator("#t_shop", Object.assign({}, TAB_DEF, { data: j.shops || [], columns: sc, height: "260px" }));
      var lc = [{ title: "때", field: "run_dt" }, { title: "종류", field: "kind" }, { title: "건수", field: "cnt", hozAlign: "right", formatter: fmtN },
        { title: "초", field: "ms", hozAlign: "right", formatter: function (x) { return (Number(x.getValue()) / 1000).toFixed(1); } }, { title: "내용", field: "memo" }];
      if (tl) tl.setData(j.logs || []); else tl = new Tabulator("#t_log", Object.assign({}, TAB_DEF, { data: j.logs || [], columns: lc, height: "240px" }));
      if (j.busy) setTimeout(load, 3000);
    });
  }
  function chart(d) {
    var s = document.getElementById("chart"), W = s.clientWidth || 800, H = 120, P = 18;
    if (!d.length) { s.innerHTML = '<text x="10" y="60">아직 기록이 없습니다. [지금 크기 기록] 을 누르거나 내일 새벽을 기다리세요.</text>'; return; }
    var mx = Math.max.apply(null, d.map(function (x) { return Number(x.mb); })) || 1, bw = Math.max(2, (W - 10) / d.length - 2), h = "";
    d.forEach(function (x, i) {
      var bh = Math.max(1, (H - P - 14) * Number(x.mb) / mx), xx = 5 + i * (bw + 2);
      h += '<rect x="' + xx + '" y="' + (H - P - bh) + '" width="' + bw + '" height="' + bh + '"><title>' + x.d + " : " + n(x.mb) + ' MB</title></rect>';
      if (i === 0 || i === d.length - 1 || i % 10 === 0) h += '<text x="' + xx + '" y="' + (H - 4) + '">' + x.d + "</text>";
    });
    h += '<text x="' + (W - 120) + '" y="12">최대 ' + n(mx) + " MB</text>";
    s.innerHTML = h;
  }
  function run(what) {
    var msg = { size: "지금 표 크기와 매장별 줄 수를 기록할까요?", purge: "보관 기간이 지난 자료를 지금 정리할까요? (되돌릴 수 없습니다)",
      optimize: "sync_row 공간을 회수할까요?\n표가 크면 몇 분 이상 걸리고, 그동안 매장 전송이 느려질 수 있습니다. 한가한 시간에 하세요." }[what];
    if (!confirm(msg)) return;
    var b = new URLSearchParams(); b.append("what", what); b.append("csrf", CSRF);
    fetch(CTX + "/admin/dbsize/run", { method: "POST", body: b }).then(function (r) { return r.json(); }).then(function (j) {
      if (!j.ok) { alert(j.err); return; }
      setTimeout(load, 800);
    });
  }
  load();
</script>
<%@ include file="include/admin_bottom.jspf" %>
