-- V260 未记录三方明细的继承意图。若已存在三方明细，迁移先失败，等待按可信来源核对，
-- 避免将历史继承值静默解释为显式覆盖。采购与销售历史明细直接保留原值。
CREATE TEMPORARY TABLE agreement_v236_customer_preflight (
  unexpected_rows BOOLEAN NOT NULL,
  CHECK (unexpected_rows = FALSE)
);

INSERT INTO agreement_v236_customer_preflight (unexpected_rows)
SELECT EXISTS (
  SELECT 1
  FROM agreement_line l
  JOIN agreement_revision r ON r.tenant_id = l.tenant_id AND r.id = l.revision_id
  JOIN agreement a ON a.tenant_id = r.tenant_id AND a.id = r.agreement_id
  WHERE a.agreement_type = 'TRIPARTITE'
);

DROP TEMPORARY TABLE agreement_v236_customer_preflight;

ALTER TABLE agreement_line
  MODIFY COLUMN customer_id BINARY(16) NULL COMMENT '保存时的三方明细有效客户，采购或销售协议为空',
  ADD COLUMN inherits_customer BOOLEAN NOT NULL DEFAULT FALSE
    COMMENT '三方明细未指定覆盖时为真，编辑时据此还原为空，历史引用仍读取有效客户'
    AFTER customer_id,
  ADD CONSTRAINT ck_agreement_line_inherits_customer
    CHECK (inherits_customer IN (FALSE, TRUE) AND (inherits_customer = FALSE OR customer_id IS NOT NULL)),
  ADD KEY ix_agreement_line_customer (tenant_id, revision_id, customer_id);
