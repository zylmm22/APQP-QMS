-- ============================================================
-- V18 演示数据微调：两台设备框原来的尺寸是按旧底图摆的，
-- 空白画布上会压住车间名称。挪到房间下半部并放大一点，标签不再折行。
-- ============================================================

UPDATE biz_floor_marker
SET pos_x = 27.0, pos_y = 26.0, width = 11.0, height = 10.0,
    line_style = 'solid', shape = 'rect', updated_at = now()
WHERE id = 4;

UPDATE biz_floor_marker
SET pos_x = 54.0, pos_y = 26.5, width = 11.0, height = 10.0,
    line_style = 'solid', shape = 'rect', updated_at = now()
WHERE id = 5;
