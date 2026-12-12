<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<script src="${ctx}/resources/stat/om.js?v=20261209"></script>
<div class="filters"><div id="shopbox"></div>
  <div class="grow" style="display:flex;gap:8px"><button type="button" class="btn pri" id="b_new">쇼핑몰 추가</button></div></div>
<section class="panel"><div class="hd"><h2>쇼핑몰</h2></div><div id="malls"></div>
  <span class="note">쇼핑몰마다 수수료 · 배송비 · 정산 방식과 주문서 엑셀의 칸을 정합니다. 줄을 누르면 고칩니다.<br>
  지급 금액 = 상품 판매 금액 × (1 − 수수료율) + 배송비 × (1 − 배송비 수수료율).  정산 방식을 [엑셀 정산금액] 으로 하면 주문서의 정산금액 칸을 그대로 씁니다 (칸이 비면 수수료율로 계산).</span></section>

<script>
(function () {
  var FLDS = [], MALLS = [], sample = null, sampleFile = null, edit = null;
  // 칸 자동 맞추기 : 제목 글 (띄어쓰기 빼고) 이 같으면 먼저, 들어 있으면 다음
  var GUESS = {
    order_no: ["주문번호", "주문 번호", "orderno"], line_no: ["상품주문번호", "주문상세번호", "품목주문번호", "주문상품번호", "주문순번", "상품주문순번"],
    order_dt: ["주문일시", "주문일자", "주문일", "결제일시", "결제일"], mall_item_cd: ["판매자상품코드", "자체상품코드", "상품코드", "상품번호"],
    item_nm: ["상품명", "주문상품명", "제품명", "상품"], opt_nm: ["옵션정보", "옵션명", "옵션내용", "옵션"], qty: ["수량", "주문수량", "구매수량"],
    price: ["판매가", "판매단가", "상품가격", "단가", "상품가"], amt: ["상품별총주문금액", "총주문금액", "결제금액", "주문금액", "판매금액", "합계금액"],
    ship_fee: ["배송비합계", "배송비금액", "배송비"], settle_amt: ["정산예정금액", "정산금액", "정산예정액"],
    buyer_nm: ["주문자명", "구매자명", "주문자", "구매자"], buyer_tel: ["주문자연락처", "구매자연락처", "주문자전화번호", "주문자휴대폰"],
    rcv_nm: ["수취인명", "수취인", "수령인", "받는분", "받는사람"], rcv_tel: ["수취인전화번호", "수취인연락처2", "받는분전화"],
    rcv_hp: ["수취인연락처1", "수취인휴대폰", "수취인연락처", "수령인연락처", "받는분핸드폰", "받는사람연락처"], zip: ["우편번호"],
    addr: ["통합배송지", "수취인주소", "배송지주소", "배송지", "주소", "받는분주소"], memo: ["배송메세지", "배송메시지", "배송메모", "배송요청사항"]
  };
  var sq = function (s) { return String(s || "").replace(/\s+/g, "").toLowerCase(); };

  function load() {
    Om.get("/stat/om/malls.json").then(function (j) {
      FLDS = j.flds; MALLS = j.malls;
      Om.grid("malls", [
        {k: "mall_cd", t: "코드"}, {k: "mall_nm", t: "쇼핑몰"}, {k: "fee_rate", t: "수수료율", f: function (v) { return St.num(v) + "%"; }},
        {k: "ship_pay", t: "배송비", f: function (v, r) { return v === "N" ? "지급 안 함" : "지급 (수수료 " + St.num(r.ship_rate) + "%)"; }},
        {k: "settle_src", t: "정산 방식", f: function (v, r) { return v === "E" ? "엑셀 정산금액" + (r.settle_ship === "Y" ? " (배송비 포함)" : "") : "수수료율 계산"; }},
        {k: "cols", t: "엑셀 칸", f: function (v) { var n = Object.keys(v || {}).length; return n ? n + "개 정함" : '<span class="tag r">안 정함</span>'; }},
        {k: "has_pw", t: "엑셀 비밀번호", f: function (v) { return St.num(v) ? "있음" : ""; }},
        {k: "use_yn", t: "사용", f: function (v) { return v === "N" ? '<span class="tag s">사용 안 함</span>' : "사용"; }}, {k: "memo", t: "메모"}
      ], MALLS, {click: open, empty: "쇼핑몰이 없습니다. [쇼핑몰 추가] 를 눌러 주세요", sum: false});
    }).catch(St.fail(St.$("malls")));
  }

  function open(m) {
    edit = m || null;
    sample = null; sampleFile = null;
    var v = m || {mall_cd: "", mall_nm: "", fee_rate: 0, ship_rate: 0, ship_pay: "Y", settle_src: "R", settle_ship: "N", ship_once: "Y", head_row: 1, sheet_no: 1, use_yn: "Y", memo: "", cols: {}};
    var sel = function (id, opts, cur) { return '<select class="in" id="' + id + '">' + opts.map(function (o) { return '<option value="' + o[0] + '"' + (o[0] === cur ? " selected" : "") + ">" + o[1] + "</option>"; }).join("") + "</select>"; };
    Om.dlgW = 900;
    Om.dlg("dlg_mall", m ? m.mall_nm + " 고치기" : "쇼핑몰 추가",
      '<div class="grid3" style="display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:10px">' +
      '<label class="fl">코드 (영문 · 숫자)<input class="in" id="m_cd" value="' + St.esc(v.mall_cd) + '"' + (m ? " disabled" : ' placeholder="비우면 자동 (M001…)"') + "></label>" +
      '<label class="fl">쇼핑몰 이름<input class="in" id="m_nm" value="' + St.esc(v.mall_nm) + '" placeholder="예 : 스마트스토어"></label>' +
      '<label class="fl">사용' + sel("m_use", [["Y", "사용"], ["N", "사용 안 함"]], v.use_yn) + "</label>" +
      '<label class="fl">판매 수수료율 (%)<input class="in" id="m_fee" type="number" step="0.01" value="' + St.num(v.fee_rate) + '"></label>' +
      '<label class="fl">배송비' + sel("m_shippay", [["Y", "쇼핑몰이 지급"], ["N", "지급 안 함"]], v.ship_pay) + "</label>" +
      '<label class="fl">배송비 수수료율 (%)<input class="in" id="m_shiprate" type="number" step="0.01" value="' + St.num(v.ship_rate) + '"></label>' +
      '<label class="fl">정산 방식' + sel("m_src", [["R", "수수료율로 계산"], ["E", "주문서 엑셀의 정산금액"]], v.settle_src) + "</label>" +
      '<label class="fl">엑셀 정산금액에 배송비' + sel("m_sship", [["N", "안 들어 있음 (따로 더함)"], ["Y", "들어 있음"]], v.settle_ship) + "</label>" +
      '<label class="fl">같은 주문의 줄마다 배송비' + sel("m_once", [["Y", "반복됨 → 첫 줄만"], ["N", "줄마다 따로"]], v.ship_once) + "</label>" +
      '<label class="fl">주문서 제목 줄 번호<input class="in" id="m_head" type="number" min="1" value="' + (v.head_row || 1) + '"></label>' +
      '<label class="fl">시트 번호<input class="in" id="m_sheet" type="number" min="1" value="' + (v.sheet_no || 1) + '"></label>' +
      '<label class="fl">엑셀 비밀번호<input class="in" id="m_pw" type="password" autocomplete="new-password" placeholder="' + (St.num(v.has_pw) ? "그대로 두려면 비워 두기" : "없으면 비워 두기") + '"></label>' +
      "</div>" +
      '<label class="fl">메모<input class="in" id="m_memo" value="' + St.esc(v.memo || "") + '"></label>' +
      '<div class="panel" style="padding:12px"><div class="hd"><h2 style="font-size:15px">주문서 엑셀 칸</h2>' +
      '<button type="button" class="btn sm" id="m_sample">주문서 샘플 올리기</button></div>' +
      '<span class="note">쇼핑몰에서 받은 주문서를 올리면 칸을 골라 정할 수 있고, 제목 글로 자동으로 맞춥니다. 칸은 제목 글로 먼저 찾고, 없으면 칸 글자 (A, B …) 로 찾습니다.</span>' +
      '<div id="m_prev" style="max-height:200px;overflow:auto"></div><div id="m_cols"></div></div>',
      (m ? '<button type="button" class="btn red" id="m_del">지우기</button>' : "") + '<button type="button" class="btn pri" id="m_save">저장</button>');
    drawCols(v.cols || {});
    St.$("m_sample").onclick = function () { Om.pickFile(function (f) { sampleFile = f; loadSample(); }); };
    St.$("m_head").onchange = function () { if (sampleFile) loadSample(); };
    St.$("m_save").onclick = save;
    if (m) St.$("m_del").onclick = function () {
      if (!confirm(m.mall_nm + " 쇼핑몰을 지울까요?")) return;
      Om.post("/stat/om/mall_del", {mall_cd: m.mall_cd}).then(function () { St.dlg("dlg_mall", false); St.toast("지웠습니다"); load(); }).catch(Om.err);
    };
  }

  function loadSample() {
    Om.up("/stat/om/sample", sampleFile, {mall_cd: edit ? edit.mall_cd : "", xls_pw: St.$("m_pw").value, head_row: St.$("m_head").value, sheet_no: St.$("m_sheet").value})
      .then(function (j) {
        sample = j;
        var hr = Math.max(1, St.num(St.$("m_head").value)) - 1;
        St.$("m_prev").innerHTML = '<table class="t"><thead><tr><th></th>' + j.letters.map(function (l) { return "<th>" + l + "</th>"; }).join("") + "</tr></thead><tbody>" +
          j.rows.map(function (r, i) {
            return "<tr" + (i === hr ? ' style="background:#EAF1FB;font-weight:700"' : "") + "><td>" + (i + 1) + "</td>" + j.letters.map(function (l, k) { return "<td>" + St.esc(r[k] || "") + "</td>"; }).join("") + "</tr>";
          }).join("") + "</tbody></table>";
        // 비어 있는 항목은 제목 글로 자동 맞춤
        var cur = readCols(), head = j.rows[hr] || [];
        FLDS.forEach(function (f) {
          if (cur[f.fld] && (cur[f.fld].col || cur[f.fld].hdr)) return;
          var words = GUESS[f.fld] || [], hit = -1;
          words.some(function (w) { var i = head.findIndex(function (h) { return sq(h) === sq(w); }); if (i >= 0) { hit = i; return true; } });
          if (hit < 0) words.some(function (w) { var i = head.findIndex(function (h) { return sq(h).indexOf(sq(w)) >= 0; }); if (i >= 0) { hit = i; return true; } });
          if (hit >= 0) cur[f.fld] = {col: j.letters[hit], hdr: head[hit]};
        });
        drawCols(cur);
        St.toast("샘플 " + j.total + "줄을 읽었습니다. 칸을 확인해 주세요");
      }).catch(Om.err);
  }

  function drawCols(cols) {
    var letters = sample ? sample.letters : [], hr = Math.max(1, St.num(St.$("m_head").value)) - 1, head = sample ? (sample.rows[hr] || []) : [];
    if (!letters.length) for (var i = 0; i < 52; i++) letters.push(i < 26 ? String.fromCharCode(65 + i) : "A" + String.fromCharCode(39 + i));
    St.$("m_cols").innerHTML = '<div style="display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:6px 14px;margin-top:8px">' + FLDS.map(function (f) {
      var c = cols[f.fld] || {col: "", hdr: ""};
      return '<div style="display:grid;grid-template-columns:150px 1fr 1fr;gap:6px;align-items:center"><span style="font-size:13px;font-weight:700">' + St.esc(f.nm) +
        (f.req === "Y" ? ' <span class="neg">*</span>' : "") + "</span>" +
        '<select class="in" data-f="' + f.fld + '"><option value="">— 없음 —</option>' + letters.map(function (l, k) {
          return '<option value="' + l + '"' + (l === c.col ? " selected" : "") + ">" + l + (head[k] ? " : " + St.esc(head[k]) : "") + "</option>";
        }).join("") + "</select>" +
        '<input class="in" data-h="' + f.fld + '" value="' + St.esc(c.hdr || "") + '" placeholder="제목 글"></div>';
    }).join("") + "</div>";
    St.$("m_cols").querySelectorAll("select[data-f]").forEach(function (s) {
      s.onchange = function () {
        var k = letters.indexOf(s.value), h = St.$("m_cols").querySelector('[data-h="' + s.getAttribute("data-f") + '"]');
        h.value = s.value && head[k] ? head[k] : "";
      };
    });
  }

  function readCols() {
    var r = {};
    if (!St.$("m_cols")) return r;
    St.$("m_cols").querySelectorAll("select[data-f]").forEach(function (s) {
      var f = s.getAttribute("data-f"), h = St.$("m_cols").querySelector('[data-h="' + f + '"]').value.trim();
      if (s.value || h) r[f] = {col: s.value, hdr: h};
    });
    return r;
  }

  function save() {
    var cols = readCols();
    if (!cols.order_no) { alert("주문번호 칸은 꼭 정해 주세요"); return; }
    if (!cols.item_nm && !cols.mall_item_cd) { alert("상품명 또는 쇼핑몰 상품코드 칸은 꼭 정해 주세요"); return; }
    var pw = St.$("m_pw").value;
    Om.post("/stat/om/mall_save", {
      "new": edit ? "N" : "Y", mall_cd: edit ? edit.mall_cd : St.$("m_cd").value, mall_nm: St.$("m_nm").value, use_yn: St.$("m_use").value,
      fee_rate: St.$("m_fee").value, ship_pay: St.$("m_shippay").value, ship_rate: St.$("m_shiprate").value, settle_src: St.$("m_src").value,
      settle_ship: St.$("m_sship").value, ship_once: St.$("m_once").value, head_row: St.$("m_head").value, sheet_no: St.$("m_sheet").value,
      xls_pw: pw, keep_pw: edit && !pw ? "Y" : "N", memo: St.$("m_memo").value, cols: JSON.stringify(cols)
    }).then(function () { St.dlg("dlg_mall", false); St.toast("저장했습니다"); load(); }).catch(Om.err);
  }

  St.$("b_new").onclick = function () { open(null); };
  Om.shopBox("shopbox", load);
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
