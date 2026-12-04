-- 保留原任职时间索引和唯一性，区分新写入的空开始日期与显式日期。历史记录无法判断原输入，保留原值。
ALTER TABLE tenant_person_position ADD COLUMN start_unspecified BOOLEAN NOT NULL DEFAULT FALSE
    COMMENT '人员档案的任职开始日期未填写；默认否，含原输入不可追溯的历史记录';
