-- 在“供应链管理”下新增“协议管理”二级目录，并将采购/销售/三方协议末级菜单移动至该目录下；
-- 目录本身不声明权限，由既有叶子页面权限（supplychain.agreement:list）决定是否展示；
-- 保留既有叶子菜单的页面身份、路由、权限码、标题及图标；系统迁移无账号上下文，审计账号为 NULL、时间由数据库按 UTC 生成。
INSERT INTO platform_menu (
    id, parent_id, type, code, title_zh, title_en, icon, sort_order, scope_type,
    created_by, created_at, updated_by, updated_at
)
SELECT
    UUID_TO_BIN('019a65d0-0274-7000-8000-000000000001'),
    id,
    'DIRECTORY',
    'builtin.navigation.supply-chain.agreements',
    '协议管理',
    'Agreement management',
    'ri/folder-line',
    1,
    'TENANT',
    NULL,
    CURRENT_TIMESTAMP(6),
    NULL,
    CURRENT_TIMESTAMP(6)
FROM platform_menu
WHERE code = 'builtin.navigation.supply-chain'
  AND type = 'DIRECTORY'
  AND scope_type = 'TENANT';

UPDATE platform_menu child
JOIN platform_menu folder
  ON folder.code = 'builtin.navigation.supply-chain.agreements'
 AND folder.type = 'DIRECTORY'
 AND folder.scope_type = 'TENANT'
SET child.parent_id = folder.id,
    child.sort_order = CASE child.component_key
        WHEN 'supply-chain/purchase-agreements' THEN 1
        WHEN 'supply-chain/sales-agreements' THEN 2
        WHEN 'supply-chain/tripartite-agreements' THEN 3
    END,
    child.version = child.version + 1,
    child.updated_by = NULL,
    child.updated_at = CURRENT_TIMESTAMP(6)
WHERE child.scope_type = 'TENANT'
  AND child.type = 'MENU'
  AND child.code IN (
      'builtin.navigation.supply-chain.purchase-agreements',
      'builtin.navigation.supply-chain.sales-agreements',
      'builtin.navigation.supply-chain.tripartite-agreements'
  )
  AND child.component_key IN (
      'supply-chain/purchase-agreements',
      'supply-chain/sales-agreements',
      'supply-chain/tripartite-agreements'
  );
