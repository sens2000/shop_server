-- 매입 · 매출 대비 일별 : 매입 현금 · 할인 칸 (본사 MySQL sens_pos)
ALTER TABLE st_in_h
  ADD COLUMN cash_amt DECIMAL(15,0) NOT NULL DEFAULT 0 COMMENT '매입 현금',
  ADD COLUMN dc_amt   DECIMAL(15,0) NOT NULL DEFAULT 0 COMMENT '매입 할인';
