-- 协议子域重建六张 agr_ 表。V268 已完成历史表名转换，本迁移在原表可用时复制和校验存量记录。
-- 迁移期间暂停写入协议表的应用实例和后台任务，避免复制完成后到换表前发生写入。
-- MySQL DDL 隐式提交。换表前发生错误时原表仍是正式表，按失败阶段清理迁移表后重新执行。

CREATE TABLE agr_agreement_v269_new (
  id BINARY(16) NOT NULL COMMENT '服务端生成的记录 UUID',
  tenant_id BINARY(16) NOT NULL COMMENT '归属租户 UUID，取自可信租户上下文',
  agreement_no VARCHAR(64) NOT NULL COMMENT '租户内唯一的协议编号',
  agreement_type VARCHAR(16) NOT NULL COMMENT '协议类型 PURCHASE、SALES 或 TRIPARTITE',
  status VARCHAR(16) NOT NULL COMMENT '协议状态 DRAFT、EFFECTIVE、EXPIRED 或 TERMINATED',
  pending_action VARCHAR(16) NOT NULL DEFAULT 'NONE' COMMENT '待处理用途 NONE、CREATE、CHANGE 或 TERMINATION',
  approval_state VARCHAR(16) NULL COMMENT '本轮审批状态，未提交时为空',
  approval_round INT NOT NULL DEFAULT 0 COMMENT '审批轮次，从零开始递增',
  approval_instance_id VARCHAR(64) NULL COMMENT '本轮工作流实例标识',
  approval_delivery_id VARCHAR(64) NULL COMMENT '本轮终态投递幂等标识',
  approval_applicant_id BINARY(16) NULL COMMENT '发起本轮审批的可信账号',
  current_revision_id BINARY(16) NULL COMMENT '当前生效修订标识',
  working_revision_id BINARY(16) NULL COMMENT '草稿或变更修订标识',
  revision_no INT NOT NULL DEFAULT 0 COMMENT '当前生效版本号，从未生效为零',
  company_id BINARY(16) NOT NULL COMMENT '治理修订的法人组织标识',
  department_id BINARY(16) NOT NULL COMMENT '治理修订的业务部门标识',
  staff_id BINARY(16) NOT NULL COMMENT '治理修订的业务员标识',
  first_effective_at TIMESTAMP(6) NULL COMMENT '首次生效的数据库 UTC 时间',
  current_effective_at TIMESTAMP(6) NULL COMMENT '当前版本生效的数据库 UTC 时间',
  termination_date DATE NULL COMMENT '申请或已生效的终止业务日期',
  termination_reason VARCHAR(500) NULL COMMENT '终止原因',
  version BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁及审批依据版本，从零开始',
  created_by BINARY(16) NULL COMMENT '创建账号 UUID，系统执行时为空',
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间，微秒精度',
  updated_by BINARY(16) NULL COMMENT '最后修改账号 UUID，系统执行时为空',
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 修改时间，微秒精度，更新时由写入语句推进',
  PRIMARY KEY (id),
  UNIQUE KEY uk_agreement_tenant_id (tenant_id, id),
  UNIQUE KEY uk_agreement_no (tenant_id, agreement_no),
  UNIQUE KEY uk_agreement_working (tenant_id, working_revision_id),
  UNIQUE KEY uk_agreement_current (tenant_id, current_revision_id),
  KEY ix_agreement_status_type (tenant_id, status, agreement_type),
  KEY ix_agreement_company_id (tenant_id, company_id),
  KEY ix_agreement_department_id (tenant_id, department_id),
  KEY ix_agreement_staff_id (tenant_id, staff_id),
  KEY ix_agreement_created_by (tenant_id, created_by),
  CHECK (agreement_type IN ('PURCHASE', 'SALES', 'TRIPARTITE')),
  CHECK (status IN ('DRAFT', 'EFFECTIVE', 'EXPIRED', 'TERMINATED')),
  CHECK (pending_action IN ('NONE', 'CREATE', 'CHANGE', 'TERMINATION')),
  CHECK (approval_state IN ('SUBMITTED', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
  CHECK (approval_round >= 0 AND revision_no >= 0 AND version >= 0)
) ENGINE=InnoDB COMMENT='供应链协议头';

CREATE TABLE agr_agreement_revision_v269_new (
  id BINARY(16) NOT NULL COMMENT '服务端生成的记录 UUID',
  tenant_id BINARY(16) NOT NULL COMMENT '归属租户 UUID，取自可信租户上下文',
  agreement_id BINARY(16) NOT NULL COMMENT '所属协议标识',
  revision_kind VARCHAR(16) NOT NULL COMMENT '修订用途 CREATE 或 CHANGE',
  revision_status VARCHAR(16) NOT NULL COMMENT '修订状态 DRAFT、SUBMITTED、EFFECTIVE、SUPERSEDED 或 DISCARDED',
  revision_no INT NULL COMMENT '生效时分配的正整数版本号',
  base_revision_id BINARY(16) NULL COMMENT '同一协议的来源修订标识',
  change_reason VARCHAR(500) NULL COMMENT '协议变更原因',
  discard_reason VARCHAR(16) NULL COMMENT '放弃修订原因，一期为 USER',
  counter_agreement_no VARCHAR(64) NULL COMMENT '对方协议编号',
  agreement_nature VARCHAR(100) NULL COMMENT '协议性质字典值',
  trade_type VARCHAR(100) NULL COMMENT '贸易类型字典值',
  signing_type VARCHAR(100) NULL COMMENT '签约类型字典值',
  company_id BINARY(16) NOT NULL COMMENT '修订的法人组织标识',
  department_id BINARY(16) NOT NULL COMMENT '修订的业务部门标识',
  staff_id BINARY(16) NOT NULL COMMENT '修订的业务员标识',
  accounting_group_id BINARY(16) NULL COMMENT '当前部门关联的核算组标识',
  counterparty_id BINARY(16) NOT NULL COMMENT '协议方业务伙伴标识',
  supplier_id BINARY(16) NULL COMMENT '供应商业务伙伴标识',
  customer_id BINARY(16) NULL COMMENT '客户业务伙伴标识',
  signing_date DATE NULL COMMENT '签约业务日期',
  signing_place VARCHAR(200) NULL COMMENT '签约地点',
  bid_no VARCHAR(64) NULL COMMENT '中标编号',
  effective_date DATE NULL COMMENT '协议生效业务日期',
  expiry_date DATE NULL COMMENT '协议失效业务日期，含当日',
  currency CHAR(3) NULL COMMENT '协议原币 ISO 4217 编码',
  local_currency CHAR(3) NOT NULL COMMENT '保存时法人组织本币 ISO 4217 快照',
  local_rate DECIMAL(18,6) NULL COMMENT '原币折本币汇率，待录入或确认时为空',
  rate_source VARCHAR(16) NOT NULL DEFAULT 'MANUAL' COMMENT '汇率来源，一期为手工录入 MANUAL',
  report1_currency CHAR(3) NULL COMMENT '第一报告币 ISO 4217 快照',
  report2_currency CHAR(3) NULL COMMENT '第二报告币 ISO 4217 快照',
  report1_rate DECIMAL(18,6) NULL COMMENT '原币折第一报告币汇率',
  report2_rate DECIMAL(18,6) NULL COMMENT '原币折第二报告币汇率',
  commission_currency CHAR(3) NULL COMMENT '付佣币种 ISO 4217 编码',
  commission_basis VARCHAR(100) NULL COMMENT '付佣依据字典值',
  commission_rate DECIMAL(7,4) NULL COMMENT '付佣比例',
  commission_party_id BINARY(16) NULL COMMENT '付佣客户业务伙伴标识',
  remark VARCHAR(1000) NULL COMMENT '修订备注',
  submitted_at TIMESTAMP(6) NULL COMMENT '修订提交的数据库 UTC 时间',
  approved_at TIMESTAMP(6) NULL COMMENT '修订终审的数据库 UTC 时间',
  effective_at TIMESTAMP(6) NULL COMMENT '修订生效的数据库 UTC 时间',
  working_key TINYINT GENERATED ALWAYS AS (CASE WHEN revision_status IN ('DRAFT', 'SUBMITTED') THEN 1 ELSE NULL END) STORED COMMENT '工作修订唯一性生成列',
  effective_key TINYINT GENERATED ALWAYS AS (CASE WHEN revision_status = 'EFFECTIVE' THEN 1 ELSE NULL END) STORED COMMENT '当前生效修订唯一性生成列',
  purchase_amount DECIMAL(18,2) NULL COMMENT '采购侧原币含税汇总金额',
  purchase_local_amount DECIMAL(18,2) NULL COMMENT '采购侧本币含税汇总金额',
  purchase_report1_amount DECIMAL(18,2) NULL COMMENT '采购侧第一报告币含税汇总金额',
  purchase_report2_amount DECIMAL(18,2) NULL COMMENT '采购侧第二报告币含税汇总金额',
  sales_amount DECIMAL(18,2) NULL COMMENT '销售侧原币含税汇总金额',
  sales_local_amount DECIMAL(18,2) NULL COMMENT '销售侧本币含税汇总金额',
  sales_report1_amount DECIMAL(18,2) NULL COMMENT '销售侧第一报告币含税汇总金额',
  sales_report2_amount DECIMAL(18,2) NULL COMMENT '销售侧第二报告币含税汇总金额',
  created_by BINARY(16) NULL COMMENT '创建账号 UUID，系统执行时为空',
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间，微秒精度',
  updated_by BINARY(16) NULL COMMENT '最后修改账号 UUID，系统执行时为空',
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 修改时间，微秒精度，更新时由写入语句推进',
  PRIMARY KEY (id),
  UNIQUE KEY uk_agreement_revision_tenant_id (tenant_id, id),
  UNIQUE KEY uk_agreement_revision_owner (tenant_id, agreement_id, id),
  UNIQUE KEY uk_agreement_revision_number (tenant_id, agreement_id, revision_no),
  UNIQUE KEY uk_agreement_revision_work (tenant_id, agreement_id, working_key),
  UNIQUE KEY uk_agreement_revision_effective (tenant_id, agreement_id, effective_key),
  KEY ix_agreement_revision_status (tenant_id, agreement_id, revision_status),
  KEY ix_agreement_revision_counterparty (tenant_id, counterparty_id),
  KEY ix_agreement_revision_dates (tenant_id, effective_date, expiry_date),
  CHECK (revision_kind IN ('CREATE', 'CHANGE')),
  CHECK (revision_status IN ('DRAFT', 'SUBMITTED', 'EFFECTIVE', 'SUPERSEDED', 'DISCARDED')),
  CHECK (revision_no > 0),
  CHECK (effective_date <= expiry_date),
  CHECK (rate_source = 'MANUAL'),
  CHECK (local_rate > 0 AND report1_rate > 0 AND report2_rate > 0)
) ENGINE=InnoDB COMMENT='供应链协议内容修订';

CREATE TABLE agr_agreement_line_v269_new (
  id BINARY(16) NOT NULL COMMENT '服务端生成的记录 UUID',
  tenant_id BINARY(16) NOT NULL COMMENT '归属租户 UUID，取自可信租户上下文',
  revision_id BINARY(16) NOT NULL COMMENT '所属协议修订标识',
  line_key BINARY(16) NOT NULL COMMENT '跨修订稳定明细标识，新建时等于本行标识',
  sort_order INT NOT NULL COMMENT '内部排序值，不作为对外明细编号',
  product_id BINARY(16) NOT NULL COMMENT '商品标识',
  unit_id BINARY(16) NOT NULL COMMENT '商品计量单位标识',
  quantity DECIMAL(24,6) NOT NULL COMMENT '商品数量，必须大于零',
  customer_id BINARY(16) NULL COMMENT '保存时的三方明细有效客户，采购或销售协议为空',
  inherits_customer BOOLEAN NOT NULL DEFAULT FALSE COMMENT '三方明细未指定覆盖时为真，编辑时据此还原为空，历史引用仍读取有效客户',
  customer_key BINARY(16) GENERATED ALWAYS AS (COALESCE(customer_id, 0x00000000000000000000000000000000)) STORED COMMENT '有效客户唯一性生成列，空客户统一使用零值',
  remark VARCHAR(500) NULL COMMENT '明细备注',
  purchase_unit_price DECIMAL(24,6) NULL COMMENT '采购侧原币含税单价',
  purchase_tax_rate DECIMAL(7,4) NULL COMMENT '采购侧税率',
  purchase_amount_incl_tax DECIMAL(18,2) NULL COMMENT '采购侧原币含税金额',
  purchase_tax_amount DECIMAL(18,2) NULL COMMENT '采购侧原币税额',
  purchase_amount_excl_tax DECIMAL(18,2) NULL COMMENT '采购侧原币不含税金额',
  purchase_unit_price_excl_tax DECIMAL(24,6) NULL COMMENT '采购侧原币不含税单价',
  purchase_local_amount DECIMAL(18,2) NULL COMMENT '采购侧本币含税金额',
  purchase_report1_amount DECIMAL(18,2) NULL COMMENT '采购侧第一报告币含税金额',
  purchase_report2_amount DECIMAL(18,2) NULL COMMENT '采购侧第二报告币含税金额',
  sales_unit_price DECIMAL(24,6) NULL COMMENT '销售侧原币含税单价',
  sales_tax_rate DECIMAL(7,4) NULL COMMENT '销售侧税率',
  sales_amount_incl_tax DECIMAL(18,2) NULL COMMENT '销售侧原币含税金额',
  sales_tax_amount DECIMAL(18,2) NULL COMMENT '销售侧原币税额',
  sales_amount_excl_tax DECIMAL(18,2) NULL COMMENT '销售侧原币不含税金额',
  sales_unit_price_excl_tax DECIMAL(24,6) NULL COMMENT '销售侧原币不含税单价',
  sales_local_amount DECIMAL(18,2) NULL COMMENT '销售侧本币含税金额',
  sales_report1_amount DECIMAL(18,2) NULL COMMENT '销售侧第一报告币含税金额',
  sales_report2_amount DECIMAL(18,2) NULL COMMENT '销售侧第二报告币含税金额',
  created_by BINARY(16) NULL COMMENT '创建账号 UUID，系统执行时为空',
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间，微秒精度',
  updated_by BINARY(16) NULL COMMENT '最后修改账号 UUID，系统执行时为空',
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 修改时间，微秒精度，更新时由写入语句推进',
  PRIMARY KEY (id),
  UNIQUE KEY uk_agreement_line_tenant_id (tenant_id, id),
  UNIQUE KEY uk_agreement_line_key (tenant_id, revision_id, line_key),
  UNIQUE KEY uk_agreement_line_product (tenant_id, revision_id, product_id, customer_key),
  KEY ix_agreement_line_customer (tenant_id, revision_id, customer_id),
  CONSTRAINT ck_agr_agreement_line_inherits_customer
    CHECK (inherits_customer IN (FALSE, TRUE) AND (inherits_customer = FALSE OR customer_id IS NOT NULL)),
  CHECK (quantity > 0),
  CHECK (purchase_unit_price >= 0 AND sales_unit_price >= 0),
  CHECK (purchase_tax_rate >= 0 AND purchase_tax_rate < 1),
  CHECK (sales_tax_rate >= 0 AND sales_tax_rate < 1)
) ENGINE=InnoDB COMMENT='供应链协议商品明细';

CREATE TABLE agr_agreement_settlement_v269_new (
  id BINARY(16) NOT NULL COMMENT '服务端生成的记录 UUID',
  tenant_id BINARY(16) NOT NULL COMMENT '归属租户 UUID，取自可信租户上下文',
  revision_id BINARY(16) NOT NULL COMMENT '所属协议修订标识',
  sort_order INT NOT NULL COMMENT '结算顺序，末行吸收金额舍入尾差',
  side VARCHAR(16) NOT NULL COMMENT '结算方向 PURCHASE 或 SALES',
  timing VARCHAR(100) NOT NULL COMMENT '结算时点字典值',
  payment_method VARCHAR(100) NOT NULL COMMENT '结算付款方式字典值',
  due_date_basis VARCHAR(100) NOT NULL COMMENT '到期日期依据字典值',
  term_days INT NULL COMMENT '账期天数，非负',
  expected_date DATE NULL COMMENT '预计结算业务日期，固定日期方式必填',
  ratio DECIMAL(7,4) NOT NULL COMMENT '结算比例，大于零且不超过一',
  amount DECIMAL(18,2) NULL COMMENT '原币结算金额',
  local_amount DECIMAL(18,2) NULL COMMENT '本币结算金额',
  report1_amount DECIMAL(18,2) NULL COMMENT '第一报告币结算金额',
  report2_amount DECIMAL(18,2) NULL COMMENT '第二报告币结算金额',
  remark VARCHAR(500) NULL COMMENT '结算备注',
  created_by BINARY(16) NULL COMMENT '创建账号 UUID，系统执行时为空',
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间，微秒精度',
  updated_by BINARY(16) NULL COMMENT '最后修改账号 UUID，系统执行时为空',
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 修改时间，微秒精度，更新时由写入语句推进',
  PRIMARY KEY (id),
  UNIQUE KEY uk_agreement_settlement_tenant_id (tenant_id, id),
  KEY ix_agreement_settlement_order (tenant_id, revision_id, sort_order),
  CHECK (side IN ('PURCHASE', 'SALES')),
  CHECK (ratio > 0 AND ratio <= 1),
  CHECK (term_days >= 0),
  CHECK (due_date_basis <> 'FIXED_DATE' OR expected_date IS NOT NULL)
) ENGINE=InnoDB COMMENT='供应链协议结算方式';

CREATE TABLE agr_agreement_term_v269_new (
  id BINARY(16) NOT NULL COMMENT '服务端生成的记录 UUID',
  tenant_id BINARY(16) NOT NULL COMMENT '归属租户 UUID，取自可信租户上下文',
  revision_id BINARY(16) NOT NULL COMMENT '所属协议修订标识',
  sort_order INT NOT NULL COMMENT '条款显示顺序',
  term_level INT NOT NULL COMMENT '条款层级，范围一至五',
  term_no VARCHAR(32) NULL COMMENT '手工条款编号',
  title VARCHAR(200) NOT NULL COMMENT '条款标题',
  content TEXT NOT NULL COMMENT '条款正文，服务端限制最多两万字符',
  template_id BINARY(16) NULL COMMENT '条款模板标识，一期为空',
  template_line_id BINARY(16) NULL COMMENT '条款模板行标识，一期为空',
  created_by BINARY(16) NULL COMMENT '创建账号 UUID，系统执行时为空',
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间，微秒精度',
  updated_by BINARY(16) NULL COMMENT '最后修改账号 UUID，系统执行时为空',
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 修改时间，微秒精度，更新时由写入语句推进',
  PRIMARY KEY (id),
  UNIQUE KEY uk_agreement_term_tenant_id (tenant_id, id),
  KEY ix_agreement_term_order (tenant_id, revision_id, sort_order),
  CHECK (term_level BETWEEN 1 AND 5)
) ENGINE=InnoDB COMMENT='供应链协议条款';

CREATE TABLE agr_agreement_approval_v269_new (
  id BINARY(16) NOT NULL COMMENT '服务端生成的记录 UUID',
  tenant_id BINARY(16) NOT NULL COMMENT '归属租户 UUID，取自可信租户上下文',
  agreement_id BINARY(16) NOT NULL COMMENT '所属协议标识',
  round_no INT NOT NULL COMMENT '协议内审批轮次，从一开始',
  purpose VARCHAR(16) NOT NULL COMMENT '审批用途 CREATE、CHANGE 或 TERMINATION',
  revision_id BINARY(16) NULL COMMENT '审批依据修订标识，终止审批为空',
  basis_version BIGINT NOT NULL COMMENT '提交时的协议依据版本',
  instance_id VARCHAR(64) NULL COMMENT '绑定的工作流实例标识，提交事务内绑定',
  applicant_id BINARY(16) NOT NULL COMMENT '提交审批的可信账号标识',
  result VARCHAR(16) NULL COMMENT '已交付终态 APPROVED、REJECTED 或 WITHDRAWN',
  delivery_id VARCHAR(64) NULL COMMENT '工作流终态投递幂等标识',
  submitted_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '提交的数据库 UTC 时间',
  completed_at TIMESTAMP(6) NULL COMMENT '终态交付的数据库 UTC 时间',
  created_by BINARY(16) NULL COMMENT '创建账号 UUID，系统执行时为空',
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间，微秒精度',
  updated_by BINARY(16) NULL COMMENT '最后修改账号 UUID，系统执行时为空',
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 修改时间，微秒精度，更新时由写入语句推进',
  PRIMARY KEY (id),
  UNIQUE KEY uk_agreement_approval_tenant_id (tenant_id, id),
  UNIQUE KEY uk_agreement_approval_round (tenant_id, agreement_id, round_no),
  UNIQUE KEY uk_agreement_approval_instance (tenant_id, instance_id),
  CHECK (round_no > 0 AND basis_version >= 0),
  CHECK (purpose IN ('CREATE', 'CHANGE', 'TERMINATION')),
  CHECK ((purpose = 'TERMINATION' AND revision_id IS NULL) OR (purpose IN ('CREATE', 'CHANGE') AND revision_id IS NOT NULL)),
  CHECK (result IN ('APPROVED', 'REJECTED', 'WITHDRAWN'))
) ENGINE=InnoDB COMMENT='供应链协议审批轮次';

-- 明确复制普通列，生成列由新表计算。复制原主键、租户归属、审计账号和微秒时间。
SET @agr_v269_original_time_zone = @@SESSION.time_zone;
SET SESSION time_zone = '+00:00';

INSERT INTO agr_agreement_v269_new (
  id, tenant_id, agreement_no, agreement_type, status, pending_action, approval_state, approval_round,
  approval_instance_id, approval_delivery_id, approval_applicant_id, current_revision_id,
  working_revision_id, revision_no, company_id, department_id, staff_id, first_effective_at,
  current_effective_at, termination_date, termination_reason, version, created_by, created_at, updated_by,
  updated_at
)
SELECT
  id, tenant_id, agreement_no, agreement_type, status, pending_action, approval_state, approval_round,
  approval_instance_id, approval_delivery_id, approval_applicant_id, current_revision_id,
  working_revision_id, revision_no, company_id, department_id, staff_id, first_effective_at,
  current_effective_at, termination_date, termination_reason, version, created_by, created_at, updated_by,
  updated_at
FROM agr_agreement;

INSERT INTO agr_agreement_revision_v269_new (
  id, tenant_id, agreement_id, revision_kind, revision_status, revision_no, base_revision_id, change_reason,
  discard_reason, counter_agreement_no, agreement_nature, trade_type, signing_type, company_id,
  department_id, staff_id, accounting_group_id, counterparty_id, supplier_id, customer_id, signing_date,
  signing_place, bid_no, effective_date, expiry_date, currency, local_currency, local_rate, rate_source,
  report1_currency, report2_currency, report1_rate, report2_rate, commission_currency, commission_basis,
  commission_rate, commission_party_id, remark, submitted_at, approved_at, effective_at, purchase_amount,
  purchase_local_amount, purchase_report1_amount, purchase_report2_amount, sales_amount, sales_local_amount,
  sales_report1_amount, sales_report2_amount, created_by, created_at, updated_by, updated_at
)
SELECT
  id, tenant_id, agreement_id, revision_kind, revision_status, revision_no, base_revision_id, change_reason,
  discard_reason, counter_agreement_no, agreement_nature, trade_type, signing_type, company_id,
  department_id, staff_id, accounting_group_id, counterparty_id, supplier_id, customer_id, signing_date,
  signing_place, bid_no, effective_date, expiry_date, currency, local_currency, local_rate, rate_source,
  report1_currency, report2_currency, report1_rate, report2_rate, commission_currency, commission_basis,
  commission_rate, commission_party_id, remark, submitted_at, approved_at, effective_at, purchase_amount,
  purchase_local_amount, purchase_report1_amount, purchase_report2_amount, sales_amount, sales_local_amount,
  sales_report1_amount, sales_report2_amount, created_by, created_at, updated_by, updated_at
FROM agr_agreement_revision;

INSERT INTO agr_agreement_line_v269_new (
  id, tenant_id, revision_id, line_key, sort_order, product_id, unit_id, quantity, customer_id,
  inherits_customer, remark, purchase_unit_price, purchase_tax_rate, purchase_amount_incl_tax,
  purchase_tax_amount, purchase_amount_excl_tax, purchase_unit_price_excl_tax, purchase_local_amount,
  purchase_report1_amount, purchase_report2_amount, sales_unit_price, sales_tax_rate, sales_amount_incl_tax,
  sales_tax_amount, sales_amount_excl_tax, sales_unit_price_excl_tax, sales_local_amount,
  sales_report1_amount, sales_report2_amount, created_by, created_at, updated_by, updated_at
)
SELECT
  id, tenant_id, revision_id, line_key, sort_order, product_id, unit_id, quantity, customer_id,
  inherits_customer, remark, purchase_unit_price, purchase_tax_rate, purchase_amount_incl_tax,
  purchase_tax_amount, purchase_amount_excl_tax, purchase_unit_price_excl_tax, purchase_local_amount,
  purchase_report1_amount, purchase_report2_amount, sales_unit_price, sales_tax_rate, sales_amount_incl_tax,
  sales_tax_amount, sales_amount_excl_tax, sales_unit_price_excl_tax, sales_local_amount,
  sales_report1_amount, sales_report2_amount, created_by, created_at, updated_by, updated_at
FROM agr_agreement_line;

INSERT INTO agr_agreement_settlement_v269_new (
  id, tenant_id, revision_id, sort_order, side, timing, payment_method, due_date_basis, term_days,
  expected_date, ratio, amount, local_amount, report1_amount, report2_amount, remark, created_by, created_at,
  updated_by, updated_at
)
SELECT
  id, tenant_id, revision_id, sort_order, side, timing, payment_method, due_date_basis, term_days,
  expected_date, ratio, amount, local_amount, report1_amount, report2_amount, remark, created_by, created_at,
  updated_by, updated_at
FROM agr_agreement_settlement;

INSERT INTO agr_agreement_term_v269_new (
  id, tenant_id, revision_id, sort_order, term_level, term_no, title, content, template_id, template_line_id,
  created_by, created_at, updated_by, updated_at
)
SELECT
  id, tenant_id, revision_id, sort_order, term_level, term_no, title, content, template_id, template_line_id,
  created_by, created_at, updated_by, updated_at
FROM agr_agreement_term;

INSERT INTO agr_agreement_approval_v269_new (
  id, tenant_id, agreement_id, round_no, purpose, revision_id, basis_version, instance_id, applicant_id,
  result, delivery_id, submitted_at, completed_at, created_by, created_at, updated_by, updated_at
)
SELECT
  id, tenant_id, agreement_id, round_no, purpose, revision_id, basis_version, instance_id, applicant_id,
  result, delivery_id, submitted_at, completed_at, created_by, created_at, updated_by, updated_at
FROM agr_agreement_approval;

SET SESSION time_zone = @agr_v269_original_time_zone;

-- 复制后启用并验证完整外键。头与修订互相引用，不能按单一插入顺序装载历史数据。
ALTER TABLE agr_agreement_revision_v269_new
  ADD CONSTRAINT fk_agr_agreement_revision_header FOREIGN KEY (tenant_id, agreement_id) REFERENCES agr_agreement_v269_new (tenant_id, id),
  ADD CONSTRAINT fk_agr_agreement_revision_base FOREIGN KEY (tenant_id, agreement_id, base_revision_id) REFERENCES agr_agreement_revision_v269_new (tenant_id, agreement_id, id);

ALTER TABLE agr_agreement_line_v269_new
  ADD CONSTRAINT fk_agr_agreement_line_revision FOREIGN KEY (tenant_id, revision_id) REFERENCES agr_agreement_revision_v269_new (tenant_id, id);

ALTER TABLE agr_agreement_settlement_v269_new
  ADD CONSTRAINT fk_agr_agreement_settlement_revision FOREIGN KEY (tenant_id, revision_id) REFERENCES agr_agreement_revision_v269_new (tenant_id, id);

ALTER TABLE agr_agreement_term_v269_new
  ADD CONSTRAINT fk_agr_agreement_term_revision FOREIGN KEY (tenant_id, revision_id) REFERENCES agr_agreement_revision_v269_new (tenant_id, id);

ALTER TABLE agr_agreement_approval_v269_new
  ADD CONSTRAINT fk_agr_agreement_approval_header FOREIGN KEY (tenant_id, agreement_id) REFERENCES agr_agreement_v269_new (tenant_id, id),
  ADD CONSTRAINT fk_agr_agreement_approval_revision FOREIGN KEY (tenant_id, agreement_id, revision_id) REFERENCES agr_agreement_revision_v269_new (tenant_id, agreement_id, id);

ALTER TABLE agr_agreement_v269_new
  ADD CONSTRAINT fk_agr_agreement_current_revision FOREIGN KEY (tenant_id, id, current_revision_id)
    REFERENCES agr_agreement_revision_v269_new (tenant_id, agreement_id, id),
  ADD CONSTRAINT fk_agr_agreement_working_revision FOREIGN KEY (tenant_id, id, working_revision_id)
    REFERENCES agr_agreement_revision_v269_new (tenant_id, agreement_id, id);

-- 同一语句原子切换六张表及各自的外键引用，应用始终通过正式 agr_ 表名访问。
RENAME TABLE
  agr_agreement TO agr_agreement_v269_old,
  agr_agreement_v269_new TO agr_agreement,
  agr_agreement_revision TO agr_agreement_revision_v269_old,
  agr_agreement_revision_v269_new TO agr_agreement_revision,
  agr_agreement_line TO agr_agreement_line_v269_old,
  agr_agreement_line_v269_new TO agr_agreement_line,
  agr_agreement_settlement TO agr_agreement_settlement_v269_old,
  agr_agreement_settlement_v269_new TO agr_agreement_settlement,
  agr_agreement_term TO agr_agreement_term_v269_old,
  agr_agreement_term_v269_new TO agr_agreement_term,
  agr_agreement_approval TO agr_agreement_approval_v269_old,
  agr_agreement_approval_v269_new TO agr_agreement_approval;

-- 先解除退役头表到退役修订的外键，再按从表到主表的顺序删除旧表。
ALTER TABLE agr_agreement_v269_old
  DROP FOREIGN KEY fk_agreement_current_revision,
  DROP FOREIGN KEY fk_agreement_working_revision;

DROP TABLE
  agr_agreement_approval_v269_old,
  agr_agreement_term_v269_old,
  agr_agreement_settlement_v269_old,
  agr_agreement_line_v269_old,
  agr_agreement_revision_v269_old,
  agr_agreement_v269_old;
