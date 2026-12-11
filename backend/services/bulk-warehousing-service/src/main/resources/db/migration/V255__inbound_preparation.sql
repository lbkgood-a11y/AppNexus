-- 到场作业的独立待办，仅保存受控业务引用。完成状态由实际质检、计量记录推导。
CREATE TABLE bw_inbound_preparation (
 id BINARY(16) NOT NULL PRIMARY KEY COMMENT '独立待办标识，取自受信分支任务',
 tenant_id BINARY(16) NOT NULL COMMENT '可信租户标识',
 task_id BINARY(16) NOT NULL COMMENT '实际到场作业标识',
 kind VARCHAR(16) NOT NULL COMMENT 'QUALITY 待质检或 METER 待计量',
 reference_code VARCHAR(128) NOT NULL COMMENT '映射的作业号、模板编码或质量策略，不接收现场凭证',
 created_by BINARY(16) NULL COMMENT '发起到场的已授权账号',
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间',
 updated_by BINARY(16) NULL COMMENT '最后更新账号',
 updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 更新时间',
 UNIQUE KEY uk_inbound_preparation (tenant_id,task_id,kind),
 CONSTRAINT chk_preparation_kind CHECK (kind IN ('QUALITY','METER'))
) DEFAULT CHARSET=utf8mb4;
