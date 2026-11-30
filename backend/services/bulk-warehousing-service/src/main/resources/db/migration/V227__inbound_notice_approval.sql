-- 待审批通知使用 DRAFT；历史已签发通知保持原状态，审批关联留空。
ALTER TABLE bw_inbound_notice
  ADD COLUMN approval_state VARCHAR(16) NULL COMMENT '审批状态 SUBMITTED、APPROVED 或 REJECTED；历史通知为空',
  ADD COLUMN approval_instance_id VARCHAR(64) NULL COMMENT '本轮绑定的公共工作流实例标识',
  ADD COLUMN approval_delivery_id VARCHAR(64) NULL COMMENT '工作流终态交付幂等标识';

-- 沿用原权限键与发号配置，现有授权只允许提交审批。
UPDATE access_permission SET name_zh='提交入仓通知审批',name_en='Submit inbound notice for approval',
  description='提交受控入仓通知，批准后由系统签发',version=version+1
WHERE scope_type='TENANT' AND code='warehousing.inbound:issue';
