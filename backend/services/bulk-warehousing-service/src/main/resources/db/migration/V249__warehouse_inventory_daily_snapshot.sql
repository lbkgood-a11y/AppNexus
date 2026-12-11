-- 库存快照归仓储模块。业务日期以计划时区确定，观测时间记录真实读取时间。
CREATE TABLE bw_inventory_daily_snapshot (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '库存日快照 UUID',
    tenant_id BINARY(16) NOT NULL COMMENT '可信租户 UUID',
    warehouse_id BINARY(16) NOT NULL COMMENT '快照所属仓库 UUID，由仓储用例先校验租户和访问权限',
    business_date DATE NOT NULL COMMENT '按计划时区计算的业务日期，用于每日幂等',
    observed_at TIMESTAMP(6) NOT NULL COMMENT '实际读取库存的数据库 UTC 时刻',
    created_by BINARY(16) NULL COMMENT '可信创建账号，固定机器主体且无真实账号时为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的创建 UTC 时间',
    updated_by BINARY(16) NULL COMMENT '可信修改账号，固定机器主体且无真实账号时为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的修改 UTC 时间',
    UNIQUE KEY uk_inventory_daily_snapshot_business (tenant_id, warehouse_id, business_date),
    UNIQUE KEY uk_inventory_daily_snapshot_owner (tenant_id, id)
);

-- 明细按商品与基础计量单位分别累计，禁止跨单位相加。
CREATE TABLE bw_inventory_daily_snapshot_line (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '库存日快照明细 UUID',
    tenant_id BINARY(16) NOT NULL COMMENT '与主快照一致的可信租户 UUID',
    snapshot_id BINARY(16) NOT NULL COMMENT '同租户库存日快照 UUID',
    product_id BINARY(16) NOT NULL COMMENT '商品 UUID',
    unit_id BINARY(16) NOT NULL COMMENT '库存基础计量单位 UUID',
    on_hand_quantity DECIMAL(42,12) NOT NULL COMMENT '实物在库数量，单位为本行的基础计量单位',
    pending_quantity DECIMAL(42,12) NOT NULL COMMENT '待检数量，单位为本行的基础计量单位',
    created_by BINARY(16) NULL COMMENT '可信创建账号，固定机器主体且无真实账号时为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的创建 UTC 时间',
    updated_by BINARY(16) NULL COMMENT '可信修改账号，固定机器主体且无真实账号时为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的修改 UTC 时间',
    UNIQUE KEY uk_inventory_daily_snapshot_line_group (tenant_id, snapshot_id, product_id, unit_id),
    CONSTRAINT fk_inventory_daily_snapshot_line_owner FOREIGN KEY (tenant_id, snapshot_id)
        REFERENCES bw_inventory_daily_snapshot(tenant_id,id)
);
