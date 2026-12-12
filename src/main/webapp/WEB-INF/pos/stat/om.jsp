<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<script src="${ctx}/resources/stat/om.js?v=20261209"></script>
<div class="filters"><div id="shopbox"></div>
  <label class="fl">쇼핑몰<select class="in" id="mall"><option value="">전체</option></select></label>
  <label class="fl" id="perbox">기간<span style="display:flex;gap:6px;align-items:center"><select class="in" id="basis"><option value="reg">올린 날</option><option value="order">주문일</option>
    <option value="out">출고일</option><option value="ret">반품일</option></select><input type="date" class="in" id="f_from"> ~ <input type="date" class="in" id="f_to"></span></label>
  <label class="fl">찾기<input class="in" id="q" placeholder="주문번호 · 상품 · 수취인 · 송장"></label>
  <label class="fl" style="flex-direction:row;align-items:center;gap:6px;padding-bottom:10px"><input type="checkbox" id="noinv"> 송장 없는 것만</label>
  <div style="display:flex;gap:8px;align-items:flex-end"><button type="button" class="btn pri" id="b_go">조회</button></div></div>

<div style="display:flex;flex-direction:column;gap:14px">
  <div style="display:flex;gap:8px;flex-wrap:wrap">
    <button type="button" class="btn pri" id="b_up">주문서 올리기</button>
    <button type="button" class="btn" id="b_inv">송장 올리기</button>
    <button type="button" class="btn" id="b_invx">송장 내려받기 (쇼핑몰용)</button>
    <button type="button" class="btn" id="b_pick">피킹 목록</button>
    <button type="button" class="btn" id="b_xls">엑셀 받기 (출고지시서)</button>
  </div>
  <section class="panel">
    <div class="hd"><div class="chips" id="tabs"></div><div style="display:flex;gap:6px;flex-wrap:wrap" id="acts"></div></div>
    <div id="sum" class="note"></div>
    <div id="list"></div>
  </section>
  <section class="panel"><div class="hd"><h2>최근 올린 주문서</h2></div><div id="ups"></div></section>
</div>

<script>
(function () {
  var st = "W", MALLS = [], rows = [], upFilter = "";
  var qs0 = new URLSearchParams(location.search);
  if (qs0.get("status")) st = qs0.get("status");
  St.$("f_from").value = St.f.from; St.$("f_to").value = St.f.to;

  function tabs(cnt) {
    cnt = cnt || {};
    var T = [["M", "맵핑 필요" + (cnt.M ? " " + cnt.M : "")], ["W", "출고 대기" + (cnt.W ? " " + cnt.W : "")], ["C", "출고 확정"], ["R", "반품"], ["X", "취소"], ["ALL", "전체"]];
    St.chips("tabs", T, st, function (v) { st = v; upFilter = ""; load(); });
    St.$("perbox").style.display = st === "M" || st === "W" ? "none" : "";
    var A = {
      M: [["map", "맵핑하기", "pri"], ["cancel", "주문 취소"], ["del", "지우기", "red"]],
      W: [["out", "출고 확정", "pri"], ["items", "제품 바꾸기"], ["remap", "다시 맵핑"], ["cancel", "주문 취소"], ["del", "지우기", "red"]],
      C: [["ret", "반품", "red"], ["unout", "출고 취소"]],
      R: [["unret", "반품 취소"]],
      X: [["restore", "취소 되돌리기"], ["del", "지우기", "red"]],
      ALL: []
    }[st];
    St.$("acts").innerHTML = A.map(function (a) { return '<button type="button" class="btn sm ' + (a[2] || "") + '" data-a="' + a[0] + '">' + a[1] + "</button>"; }).join("");
    St.$("acts").querySelectorAll("[data-a]").forEach(function (b) { b.onclick = function () { act(b.getAttribute("data-a")); }; });
  }

  var COLS = [
    {k: "st_nm", t: "상태", f: function (v, r) { return Om.stTag(r.status, v) + (r.close_id ? ' <span class="tag b">마감</span>' : ""); }},
    {k: "mall_nm", t: "쇼핑몰"}, {k: "order_no", t: "주문번호"}, {k: "order_dt", t: "주문일"},
    {k: "item_nm", t: "상품명", w: 260}, {k: "opt_nm", t: "옵션", w: 160}, {k: "qty", t: "수량", n: 1}, {k: "amt", t: "판매 금액", n: 1}, {k: "ship_fee", t: "배송비", n: 1},
    {k: "items", t: "우리 제품", w: 260, f: function (v, r) { return v ? St.esc(v) : r.status === "M" ? '<span class="neg">맵핑 필요</span>' : ""; }},
    {k: "rcv_nm", t: "수취인"}, {k: "rcv_hp", t: "연락처"}, {k: "addr", t: "주소", w: 260}, {k: "memo", t: "배송 메모", w: 160},
    {k: "courier", t: "택배사"}, {k: "inv_no", t: "송장번호"}, {k: "out_dt", t: "출고일"}, {k: "ret_dt", t: "반품일"}];

  function load() {
    var p = {status: st, mall: St.$("mall").value, q: St.$("q").value, noinv: St.$("noinv").checked ? "Y" : "", basis: St.$("basis").value,
      from: St.$("f_from").value, to: St.$("f_to").value, up_id: upFilter};
    Om.get("/stat/om/orders.json", p).then(function (j) {
      rows = j.rows;
      tabs(j.cnt);
      var sq = 0, sa = 0;
      rows.forEach(function (r) { sq += St.num(r.qty); sa += St.num(r.amt) + St.num(r.ship_fee); });
      St.$("sum").innerHTML = (upFilter ? '<span class="tag b">방금 올린 주문서만</span> <a href="#" id="clrup">모두 보기</a> · ' : "") +
        "주문 " + St.won(rows.length) + "건 · 수량 " + St.won(sq) + " · 금액 (배송비 포함) " + St.won(sa) + "원" + (j.limit ? " · 앞 5,000건만 보입니다" : "");
      if (St.$("clrup")) St.$("clrup").onclick = function (e) { e.preventDefault(); upFilter = ""; load(); };
      Om.grid("list", COLS, rows, {check: st !== "ALL", key: "ord_id", click: detail,
        empty: {M: "맵핑이 필요한 주문이 없습니다", W: "출고 대기 주문이 없습니다. [주문서 올리기] 를 눌러 주세요"}[st] || "주문이 없습니다"});
      Om.grid("ups", [{k: "reg_dt", t: "올린 때"}, {k: "mall_nm", t: "쇼핑몰"}, {k: "file_nm", t: "파일", w: 260}, {k: "row_cnt", t: "줄", n: 1},
        {k: "new_cnt", t: "새 주문", n: 1}, {k: "dup_cnt", t: "이미 있음", n: 1}, {k: "unmap_cnt", t: "맵핑 필요", n: 1}], j.ups,
        {sum: false, click: function (u) { upFilter = u.up_id; st = "ALL"; load(); }, empty: "올린 주문서가 없습니다"});
    }).catch(St.fail(St.$("list")));
  }

  function picked() { return Om.sel("list"); }

  function act(a) {
    var sel = picked();
    if (a === "map") { if (!sel.length) { alert("맵핑할 주문을 골라 주세요"); return; } mapDlg(sel[0]); return; }
    if (a === "items") { if (sel.length !== 1) { alert("제품을 바꿀 주문을 하나만 골라 주세요"); return; } itemsDlg(sel[0]); return; }
    if (!sel.length) { alert("주문을 골라 주세요"); return; }
    var nm = {out: "출고 확정", unout: "출고 취소", ret: "반품", unret: "반품 취소", cancel: "주문 취소", restore: "취소 되돌리기", remap: "다시 맵핑", del: "지우기"}[a];
    var p = {act: a, ids: sel.map(function (r) { return r.ord_id; }).join(",")};
    if (a === "out") {
      var d = prompt(sel.length + "건을 출고 확정합니다. 출고일 (YYYY-MM-DD) :", Om.today());
      if (!d) return;
      p.out_dt = d;
    } else if (a === "ret") {
      var rd = prompt(sel.length + "건을 반품 처리합니다.\n마감한 주문은 다음 마감에서 지급 금액을 빼고, 재고 반영 자료 (반품) 를 만듭니다.\n\n반품일 (YYYY-MM-DD) :", Om.today());
      if (!rd) return;
      p.out_dt = rd;
    } else if (!confirm(sel.length + "건을 " + nm + " 할까요?" + (a === "del" ? "\n(지운 주문은 되돌릴 수 없습니다)" : ""))) return;
    Om.post("/stat/om/order_act", p).then(function (j) {
      St.toast(nm + " " + j.count + "건" + (j.skip ? " (상태가 맞지 않아 " + j.skip + "건 건너뜀)" : "") + (j.mapped ? " · 맵핑 " + j.mapped + "건" : ""), 4000);
      load();
    }).catch(Om.err);
  }

  function detail(r) {
    var L = function (t, v) { return "<tr><th style='width:120px'>" + t + "</th><td style='white-space:normal'>" + St.esc(v == null ? "" : v) + "</td></tr>"; };
    Om.dlgW = 720;
    Om.dlg("dlg_ord", r.mall_nm + " " + r.order_no,
      '<table class="t">' + L("상태", r.st_nm) + L("주문번호 / 상세", r.order_no + " / " + r.line_no) + L("주문일", r.order_dt) + L("상품", r.item_nm) + L("옵션", r.opt_nm) +
      L("수량 · 금액", St.won(r.qty) + "개 · " + St.won(r.amt) + "원 (배송비 " + St.won(r.ship_fee) + ")") + L("정산 금액 (엑셀)", r.settle_amt == null ? "" : St.won(r.settle_amt)) +
      L("우리 제품", r.items || "맵핑 필요") + L("맵핑 키 · 옵션", r.map_key + (r.map_opt ? " / " + r.map_opt : "")) + L("주문자", r.buyer_nm) +
      L("수취인", r.rcv_nm + " " + r.rcv_hp) + L("주소", (r.zip ? "(" + r.zip + ") " : "") + r.addr) + L("배송 메모", r.memo) +
      L("송장", r.courier + " " + r.inv_no) + L("출고일", r.out_dt) + (r.ret_dt ? L("반품일", r.ret_dt) : "") + "</table>",
      (r.status === "M" ? '<button type="button" class="btn pri" id="d_map">맵핑하기</button>' : "") +
      (r.status === "M" || r.status === "W" ? '<button type="button" class="btn" id="d_items">이 주문만 제품 바꾸기</button>' : ""));
    if (St.$("d_map")) St.$("d_map").onclick = function () { St.dlg("dlg_ord", false); mapDlg(r); };
    if (St.$("d_items")) St.$("d_items").onclick = function () { St.dlg("dlg_ord", false); itemsDlg(r); };
  }

  /** 맵핑 저장 → 같은 쇼핑몰 상품의 맵핑 필요 주문 모두 출고 대기로 */
  function mapDlg(r) {
    var mallOpts = '<option value="">공통 (모든 쇼핑몰)</option>' + MALLS.map(function (m) { return '<option value="' + St.esc(m.mall_cd) + '">' + St.esc(m.mall_nm) + "</option>"; }).join("");
    var info = "<b>" + St.esc(r.mall_nm) + "</b> · " + St.esc(r.item_nm) + (r.opt_nm ? " / " + St.esc(r.opt_nm) : "") +
      '<div style="display:grid;grid-template-columns:1fr 2fr 2fr;gap:8px;margin-top:6px">' +
      '<label class="fl">쇼핑몰<select class="in" id="mp_mall">' + mallOpts + "</select></label>" +
      '<label class="fl">쇼핑몰 상품코드 또는 상품명<input class="in" id="mp_key" value="' + St.esc(r.map_key) + '"></label>' +
      '<label class="fl">옵션 (비우면 옵션 상관없이)<input class="in" id="mp_opt" value="' + St.esc(r.map_opt) + '"></label></div>';
    Om.pickItems("맵핑하기", info, [], function (items, close) {
      Om.post("/stat/om/map_save", {mall_cd: St.$("mp_mall").value, map_key: St.$("mp_key").value, map_opt: St.$("mp_opt").value, items: JSON.stringify(items)})
        .then(function (j) { close(); St.toast("맵핑했습니다. 출고 대기로 간 주문 " + j.mapped + "건 · 남은 맵핑 필요 " + j.left + "건", 4500); load(); }).catch(Om.err);
    });
  }

  /** 이 주문만 제품 바꾸기 (맵핑은 그대로) */
  function itemsDlg(r) {
    var init = [];
    (r.items || "").split(" / ").forEach(function (s) {
      var m = s.match(/^(\S+) (.*) × ([\d.]+)$/);
      if (m) init.push({cd: m[1], nm: m[2], qty: Math.max(1, Math.round(St.num(m[3]) / Math.max(1, St.num(r.qty))))});
    });
    Om.pickItems("이 주문만 제품 바꾸기", St.esc(r.order_no) + " · " + St.esc(r.item_nm) + " × " + St.won(r.qty) + "<br>수량은 주문 1개당 수량입니다 (주문 수량을 곱해서 나눔).", init, function (items, close) {
      Om.post("/stat/om/order_items", {ord_id: r.ord_id, items: JSON.stringify(items)}).then(function () { close(); St.toast("바꿨습니다"); load(); }).catch(Om.err);
    });
  }

  // ---------------------------------------------------------------- 주문서 올리기
  St.$("b_up").onclick = function () {
    var use = MALLS.filter(function (m) { return m.use_yn !== "N"; });
    if (!use.length) { if (confirm("쇼핑몰이 없습니다. [쇼핑몰 · 엑셀 설정] 으로 갈까요?")) location.href = CTX + "/stat/om/malls"; return; }
    var file = null;
    Om.dlg("dlg_up", "주문서 올리기",
      '<label class="fl">쇼핑몰<select class="in" id="u_mall">' + use.map(function (m) {
        return '<option value="' + St.esc(m.mall_cd) + '"' + (m.mall_cd === St.$("mall").value ? " selected" : "") + ">" + St.esc(m.mall_nm) + (Object.keys(m.cols || {}).length ? "" : " (엑셀 칸 설정 없음)") + "</option>";
      }).join("") + "</select></label>" +
      '<div style="display:flex;gap:8px;align-items:center"><button type="button" class="btn" id="u_file">파일 고르기</button><span id="u_fn" class="note">고른 파일 없음</span></div>' +
      '<div class="note">같은 주문 (주문번호 + 상세번호) 은 다시 올려도 건너뜁니다. 맵핑된 상품은 제품별로 나뉘어 바로 출고 대기가 됩니다.</div><div id="u_res"></div>',
      '<button type="button" class="btn pri" id="u_go">올리기</button>');
    St.$("u_file").onclick = function () { Om.pickFile(function (f) { file = f; St.$("u_fn").textContent = f.name; }); };
    St.$("u_go").onclick = function () {
      if (!file) { alert("파일을 골라 주세요"); return; }
      St.$("u_go").disabled = true;
      Om.up("/stat/om/upload", file, {mall_cd: St.$("u_mall").value}).then(function (j) {
        St.$("u_res").innerHTML = '<div class="okmsg" style="padding:10px;border-radius:8px;background:#ECFDF5">읽은 줄 ' + St.won(j.rows) + " · 새 주문 <b>" + St.won(j["new"]) + "</b> · 이미 있음 " + St.won(j.dup) +
          "<br>출고 대기 " + St.won(j.mapped) + " · <b class='neg'>맵핑 필요 " + St.won(j.unmap) + "</b></div>" +
          (j.miss && j.miss.length ? '<div class="err">주문서에서 못 찾은 칸 : ' + St.esc(j.miss.join(", ")) + "</div>" : "") +
          (j.errs && j.errs.length ? '<div class="err">' + j.errs.map(St.esc).join("<br>") + "</div>" : "");
        St.$("u_go").disabled = false;
        file = null; St.$("u_fn").textContent = "고른 파일 없음";
        upFilter = j.up_id; st = "ALL";
        load();
      }).catch(function (e) { St.$("u_go").disabled = false; Om.err(e); });
    };
  };

  // ---------------------------------------------------------------- 송장
  St.$("b_inv").onclick = function () {
    Om.get("/stat/om/inv_conf.json").then(function (j) {
      var c = j.conf, file = null;
      var I = function (id, t, v, ph) { return '<label class="fl">' + t + '<input class="in" id="' + id + '" value="' + St.esc(v || "") + '" placeholder="' + (ph || "칸 글자 (A) 또는 제목 글") + '"></label>'; };
      Om.dlgW = 720;
      Om.dlg("dlg_inv", "송장 올리기",
        '<div class="note">택배사 프로그램에서 받은 송장 엑셀을 올리면 주문번호로 주문을 찾아 송장번호를 넣습니다. 칸은 엑셀 칸 글자 (A, B …) 또는 제목 글로 정합니다.</div>' +
        '<div style="display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:10px">' +
        I("v_head", "제목 줄 번호 (없으면 0)", c.head_row || "1", "1") + I("v_order", "주문번호 칸 *", c.c_order) + I("v_line", "주문상세번호 칸 (있으면)", c.c_line) +
        I("v_inv", "송장번호 칸 *", c.c_inv) + I("v_cour", "택배사 칸 (있으면)", c.c_courier) + I("v_defc", "택배사 (칸이 없을 때)", c.courier, "예 : CJ대한통운") + "</div>" +
        '<label style="display:flex;gap:8px;align-items:center"><input type="checkbox" id="v_auto"' + (c.auto_out === "Y" ? " checked" : "") + "> 송장이 들어간 출고 대기 주문은 오늘 날짜로 출고 확정</label>" +
        '<div style="display:flex;gap:8px;align-items:center"><button type="button" class="btn" id="v_file">파일 고르기</button><span id="v_fn" class="note">고른 파일 없음</span></div><div id="v_res"></div>',
        '<button type="button" class="btn pri" id="v_go">올리기</button>');
      St.$("v_file").onclick = function () { Om.pickFile(function (f) { file = f; St.$("v_fn").textContent = f.name; }); };
      St.$("v_go").onclick = function () {
        if (!file) { alert("파일을 골라 주세요"); return; }
        Om.up("/stat/om/inv_upload", file, {head_row: St.$("v_head").value, c_order: St.$("v_order").value, c_line: St.$("v_line").value, c_inv: St.$("v_inv").value,
          c_courier: St.$("v_cour").value, courier: St.$("v_defc").value, auto_out: St.$("v_auto").checked ? "Y" : "N"}).then(function (r) {
          St.$("v_res").innerHTML = '<div style="padding:10px;border-radius:8px;background:#ECFDF5">송장 줄 ' + St.won(r.rows) + " · 넣은 주문 <b>" + St.won(r.updated) + "</b>" +
            (r.out ? " · 출고 확정 " + St.won(r.out) : "") + (r.notfound ? " · <b class='neg'>못 찾은 줄 " + St.won(r.notfound) + "</b>" : "") + "</div>" +
            (r.nf && r.nf.length ? '<div class="err">못 찾은 주문번호 : ' + r.nf.map(St.esc).join(", ") + "</div>" : "");
          file = null; St.$("v_fn").textContent = "고른 파일 없음";
          load();
        }).catch(Om.err);
      };
    }).catch(Om.err);
  };

  St.$("b_invx").onclick = function () {
    Om.dlg("dlg_invx", "송장 내려받기 (쇼핑몰에 올릴 파일)",
      '<div style="display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:10px"><label class="fl">쇼핑몰<select class="in" id="x_mall"><option value="">전체</option>' +
      MALLS.map(function (m) { return '<option value="' + St.esc(m.mall_cd) + '">' + St.esc(m.mall_nm) + "</option>"; }).join("") + "</select></label>" +
      '<label class="fl">송장 넣은 날 부터<input type="date" class="in" id="x_from" value="' + Om.today() + '"></label><label class="fl">까지<input type="date" class="in" id="x_to" value="' + Om.today() + '"></label></div>' +
      '<div class="note">주문번호 · 상세번호 · 택배사 · 송장번호를 엑셀로 받습니다. 쇼핑몰의 송장 일괄 등록 양식에 맞게 칸을 옮겨 올리세요.</div>',
      '<button type="button" class="btn pri" id="x_go">받기</button>');
    St.$("x_go").onclick = function () {
      Om.get("/stat/om/inv_export.json", {mall: St.$("x_mall").value, from: St.$("x_from").value, to: St.$("x_to").value}).then(function (j) {
        if (!j.rows.length) { alert("기간 안에 송장이 들어간 주문이 없습니다"); return; }
        St.xlsx("송장_" + (St.$("x_mall").value || "전체") + "_" + St.$("x_from").value + ".xlsx", ["쇼핑몰", "주문번호", "주문상세번호", "택배사", "송장번호", "수취인", "상품명", "옵션", "수량", "송장 넣은 때"],
          j.rows.map(function (r) { return [r.mall_nm, r.order_no, r.line_no, r.courier, r.inv_no, r.rcv_nm, r.item_nm, r.opt_nm, St.num(r.qty), r.inv_dt]; }));
      }).catch(Om.err);
    };
  };

  // ---------------------------------------------------------------- 피킹 · 엑셀
  St.$("b_pick").onclick = function () {
    Om.get("/stat/om/picking.json", {mall: St.$("mall").value}).then(function (j) {
      Om.dlgW = 820;
      Om.dlg("dlg_pk", "피킹 목록 (출고 대기 주문의 제품별 합계, 재고는 본사 현재고)", '<div id="pk_t"></div>', '<button type="button" class="btn" id="pk_x">엑셀 받기</button>');
      var cols = [{k: "item_cd", t: "제품코드"}, {k: "brand_nm", t: "브랜드"}, {k: "item_nm", t: "제품명", w: 260}, {k: "opt_nm", t: "옵션"}, {k: "barcode", t: "바코드"}, {k: "ords", t: "주문", n: 1}, {k: "qty", t: "출고 수량", n: 1}];
      if (j.stock) cols.push({k: "stock", t: "본사 현재고", n: 1, sum: false, f: function (v, r) { var s = v == null ? "" : St.won(v); return v != null && St.num(v) < St.num(r.qty) ? '<span class="neg">' + s + " (부족)</span>" : s; }});
      Om.grid("pk_t", cols, j.rows, {empty: "출고 대기 주문이 없습니다"});
      St.$("pk_x").onclick = function () {
        St.xlsx("피킹목록_" + Om.today() + ".xlsx", cols.map(function (c) { return c.t; }), j.rows.map(function (r) { return cols.map(function (c) { return c.n ? St.num(r[c.k]) : r[c.k] == null ? "" : String(r[c.k]); }); }));
      };
    }).catch(Om.err);
  };

  St.$("b_xls").onclick = function () {
    var sel = picked(), list = sel.length ? sel : rows;
    if (!list.length) { alert("받을 주문이 없습니다"); return; }
    St.xlsx("출고지시서_" + Om.today() + ".xlsx", ["상태", "쇼핑몰", "주문번호", "주문상세번호", "주문일", "상품명", "옵션", "수량", "판매금액", "배송비", "우리 제품", "주문자", "수취인", "연락처", "우편번호", "주소", "배송메모", "택배사", "송장번호", "출고일", "반품일"],
      list.map(function (r) { return [r.st_nm, r.mall_nm, r.order_no, r.line_no, r.order_dt, r.item_nm, r.opt_nm, St.num(r.qty), St.num(r.amt), St.num(r.ship_fee), r.items || "", r.buyer_nm, r.rcv_nm, r.rcv_hp, r.zip, r.addr, r.memo, r.courier, r.inv_no, r.out_dt || "", r.ret_dt || ""]; }));
  };

  function loadMalls() {
    return Om.get("/stat/om/malls.json").then(function (j) {
      MALLS = j.malls;
      St.$("mall").innerHTML = '<option value="">전체</option>' + MALLS.map(function (m) { return '<option value="' + St.esc(m.mall_cd) + '">' + St.esc(m.mall_nm) + "</option>"; }).join("");
    }).catch(St.fail(St.$("list")));
  }
  St.$("b_go").onclick = function () { upFilter = ""; load(); };
  St.$("q").onkeydown = function (e) { if (e.key === "Enter") { upFilter = ""; load(); } };
  Om.shopBox("shopbox", function () { upFilter = ""; loadMalls().then(load); });
  tabs({});
  loadMalls().then(load);
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
