-- 退役跳转到成员数据权限的内置仓储入口。保留 V213 供已有环境校验 Flyway 历史。
DELETE FROM platform_menu
WHERE id = UUID_TO_BIN('019a65d0-0213-7000-8000-000000000001')
  AND scope_type = 'TENANT' AND type = 'MENU';
