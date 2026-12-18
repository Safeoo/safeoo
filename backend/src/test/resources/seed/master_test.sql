-- 마스터 seed (PROJECT_SPEC F01-01). 생성: simulator/generate_master.py --seed 42 --profile test
-- 손으로 고치지 않는다. 생성기를 고쳐 다시 만든다. 모든 이름·코드는 가상 데이터다(DEC-015).
-- 빈 마스터 테이블에 넣는다. 컬럼은 PROJECT_SPEC §8.3 DDL 기준.
-- 건수: 사업장 25, 공급사 4, 납품처 2, 품목 5, BOM 3
BEGIN;

INSERT INTO site (site_code, site_type, name, expected_interval_min) VALUES
  ('F01', 'FACTORY', '제1공장 (가상)', 60),
  ('F02', 'FACTORY', '제2공장 (가상)', 60),
  ('F03', 'FACTORY', '제3공장 (가상)', 60),
  ('F04', 'FACTORY', '제4공장 (가상)', 60),
  ('F05', 'FACTORY', '제5공장 (가상)', 60),
  ('D01', 'DC', '제1물류센터 (가상)', 60),
  ('D02', 'DC', '제2물류센터 (가상)', 60),
  ('D03', 'DC', '제3물류센터 (가상)', 60),
  ('D04', 'DC', '제4물류센터 (가상)', 60),
  ('D05', 'DC', '제5물류센터 (가상)', 60),
  ('D06', 'DC', '제6물류센터 (가상)', 60),
  ('D07', 'DC', '제7물류센터 (가상)', 60),
  ('D08', 'DC', '제8물류센터 (가상)', 60),
  ('D09', 'DC', '제9물류센터 (가상)', 60),
  ('D10', 'DC', '제10물류센터 (가상)', 60),
  ('D11', 'DC', '제11물류센터 (가상)', 60),
  ('D12', 'DC', '제12물류센터 (가상)', 60),
  ('D13', 'DC', '제13물류센터 (가상)', 60),
  ('D14', 'DC', '제14물류센터 (가상)', 60),
  ('D15', 'DC', '제15물류센터 (가상)', 60),
  ('D16', 'DC', '제16물류센터 (가상)', 60),
  ('D17', 'DC', '제17물류센터 (가상)', 60),
  ('D18', 'DC', '제18물류센터 (가상)', 60),
  ('D19', 'DC', '제19물류센터 (가상)', 60),
  ('D20', 'DC', '제20물류센터 (가상)', 60);

INSERT INTO supplier (supplier_code, name, is_virtual) VALUES
  ('S003', '가상공급사 S003', TRUE),
  ('S017', '가상공급사 S017', TRUE),
  ('S026', '가상공급사 S026', TRUE),
  ('S037', '가상공급사 S037', TRUE);

INSERT INTO customer (customer_code, name, region) VALUES
  ('C0042', '경기 외식 C0042 (가상)', '경기'),
  ('C0107', '제주 편의점 C0107 (가상)', '제주');

-- supplier_id는 공급사 코드로 찾는다
INSERT INTO item (item_code, item_type, name, unit, barcode, report_no, category, supplier_id, shelf_life_days, is_recall_linked)
SELECT v.item_code, v.item_type, v.name, v.unit, v.barcode, v.report_no, v.category, s.supplier_id, v.shelf_life_days, FALSE
FROM (VALUES
  ('M0101', 'MATERIAL', '정제염 캐나다산 상급', 'KG', NULL, NULL, '양념류', 'S003', 90),
  ('M0200', 'MATERIAL', '들깨 미국산 A등급', 'KG', NULL, NULL, '유지원료', 'S037', 70),
  ('M0412', 'MATERIAL', '대두유 미국산 B등급', 'KG', NULL, NULL, '유지원료', 'S017', 180),
  ('M0545', 'MATERIAL', 'PET병 500ml', 'EA', NULL, NULL, '포장재', 'S026', 338),
  ('P0123', 'PRODUCT', '소면 저염 400g', 'EA', '2037389877518', 'V5366377805292', '면류', NULL, 180)
) AS v (item_code, item_type, name, unit, barcode, report_no, category, supplier_code, shelf_life_days)
LEFT JOIN supplier s ON s.supplier_code = v.supplier_code
ORDER BY v.item_code;

-- product_id·material_id는 품목 코드로 찾는다
INSERT INTO bom (product_id, material_id, qty_per_unit)
SELECT p.item_id, m.item_id, v.qty_per_unit::numeric
FROM (VALUES
  ('P0123', 'M0101', '0.2000'),
  ('P0123', 'M0412', '0.5000'),
  ('P0123', 'M0545', '1.0000')
) AS v (product_code, material_code, qty_per_unit)
JOIN item p ON p.item_code = v.product_code
JOIN item m ON m.item_code = v.material_code
ORDER BY v.product_code, v.material_code;

COMMIT;
