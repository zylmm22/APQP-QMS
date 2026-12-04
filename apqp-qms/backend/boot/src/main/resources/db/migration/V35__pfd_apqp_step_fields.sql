-- PFD 工序补齐 APQP 过程流程图常用信息。
ALTER TABLE biz_process_step ADD COLUMN material_name VARCHAR(200);
ALTER TABLE biz_process_step ADD COLUMN measurement_equipment VARCHAR(200);
ALTER TABLE biz_process_step ADD COLUMN product_char VARCHAR(500);
ALTER TABLE biz_process_step ADD COLUMN process_char VARCHAR(500);
ALTER TABLE biz_process_step ADD COLUMN special_symbol VARCHAR(100);
