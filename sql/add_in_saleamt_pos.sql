-- SHOP2026 매장 DB (SQL Anywhere, ODBC eshop) : 매입 할인 칸
--   기존 프로그램 ip01_mst.saleamt 에 해당.  이미 있으면 실행하지 마세요.
ALTER TABLE tb_in_h ADD saleamt NUMERIC(15,0) DEFAULT 0;
UPDATE tb_in_h SET saleamt = 0 WHERE saleamt IS NULL;
COMMIT;
