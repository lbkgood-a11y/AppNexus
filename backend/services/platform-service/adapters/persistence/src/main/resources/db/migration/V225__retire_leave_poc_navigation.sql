-- 关闭已退役的请假 PoC 导航入口，保留菜单标识供历史记录引用。
UPDATE platform_menu
SET enabled = FALSE
WHERE scope_type = 'TENANT'
  AND component_key = 'workflow/leave'
  AND enabled = TRUE;
