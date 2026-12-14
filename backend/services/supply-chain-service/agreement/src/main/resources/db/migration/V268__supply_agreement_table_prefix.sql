-- 协议子域自有表统一使用 agr_ 前缀（2026-12-11 确认，见《模块归属与命名规范》supply-chain-service 行）。
-- 仅改表名，不改列、数据、索引及约束；MySQL RENAME TABLE 在同一语句内原子完成，
-- 外键引用随被引用表自动指向新表名。既有 uk_/ix_/fk_/ck_agreement_* 约束名在库内仍唯一，保持不变，
-- 避免为改名而删除重建外键。V260、V261 为已执行的历史迁移，不回改。
RENAME TABLE
  agreement TO agr_agreement,
  agreement_revision TO agr_agreement_revision,
  agreement_line TO agr_agreement_line,
  agreement_settlement TO agr_agreement_settlement,
  agreement_term TO agr_agreement_term,
  agreement_approval TO agr_agreement_approval;
