-- 平台双语错误文案。无租户归属，语义和允许参数仍由代码定义。
CREATE TABLE platform_error_message (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '文案草稿 UUID',
    error_code VARCHAR(96) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '稳定公开错误码',
    text_zh VARCHAR(500) NOT NULL COMMENT '简体中文待发布纯文本',
    text_en VARCHAR(500) NOT NULL COMMENT '英文待发布纯文本',
    version BIGINT NOT NULL COMMENT '编辑、发布和回滚的并发版本，从 0 开始',
    created_by BINARY(16) NOT NULL COMMENT '创建草稿的可信账号 UUID',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的创建 UTC 时间',
    updated_by BINARY(16) NOT NULL COMMENT '最近修改的可信账号 UUID',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的修改 UTC 时间',
    UNIQUE KEY uk_error_message_code (error_code)
) COMMENT='平台错误文案草稿';

CREATE TABLE platform_error_message_revision (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '不可变发布版本 UUID',
    error_code VARCHAR(96) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '对应稳定错误码',
    version BIGINT NOT NULL COMMENT '发布或回滚产生的单调版本',
    contract VARCHAR(500) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '发布时的分类和参数定义签名',
    text_zh VARCHAR(500) NOT NULL COMMENT '已发布简体中文',
    text_en VARCHAR(500) NOT NULL COMMENT '已发布英文',
    created_by BINARY(16) NOT NULL COMMENT '可信发布或回滚账号 UUID',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的发布 UTC 时间',
    updated_by BINARY(16) NOT NULL COMMENT '不可变版本的原发布账号 UUID',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '不可变版本的原发布 UTC 时间',
    UNIQUE KEY uk_error_message_revision (error_code, version)
) COMMENT='平台错误文案的不可变双语发布历史';

-- 默认沿用平台管理角色来源，读写权限各有独立操作，可分别收敛。
INSERT INTO access_permission(id,scope_type,code,resource,action,name_zh,name_en,description)
VALUES
(UUID_TO_BIN('019a65d0-0229-7000-8000-000000000001'),'PLATFORM','platform.errormessage:read','platform.errormessage','read','查询异常文案','Read error messages','读取错误文案及发布历史'),
(UUID_TO_BIN('019a65d0-0229-7000-8000-000000000002'),'PLATFORM','platform.errormessage:save','platform.errormessage','save','保存异常文案','Save error messages','保存草稿而不发布'),
(UUID_TO_BIN('019a65d0-0229-7000-8000-000000000003'),'PLATFORM','platform.errormessage:preview','platform.errormessage','preview','预览异常文案','Preview error messages','校验双语模板并使用受控参数预览'),
(UUID_TO_BIN('019a65d0-0229-7000-8000-000000000004'),'PLATFORM','platform.errormessage:publish','platform.errormessage','publish','发布异常文案','Publish error messages','发布两种语言的同一版本'),
(UUID_TO_BIN('019a65d0-0229-7000-8000-000000000005'),'PLATFORM','platform.errormessage:rollback','platform.errormessage','rollback','回滚异常文案','Roll back error messages','以新的发布版本恢复历史文本');

INSERT INTO access_role_permission(role_id,permission_id,scope_type,granted_by,created_by,updated_by)
SELECT rp.role_id,p.id,'PLATFORM',rp.granted_by,rp.granted_by,rp.granted_by
FROM access_role_permission rp JOIN access_permission source ON source.id=rp.permission_id
JOIN access_permission p ON p.resource='platform.errormessage' AND p.scope_type='PLATFORM'
WHERE source.code='tenant:read' AND rp.scope_type='PLATFORM';

-- 平台菜单由统一导航管理，只有查询权限可见。
INSERT INTO platform_menu(id,parent_id,type,code,title_zh,title_en,route_path,component_key,icon,permission_code,sort_order,scope_type)
VALUES (UUID_TO_BIN('019a65d0-0229-7000-8000-000000000006'),UUID_TO_BIN('019a65d0-0027-7000-8000-000000000001'),
 'MENU','builtin.navigation.platform.error-messages','异常文案','Error messages','/platform/error-messages','platform/error-messages','ri/translate-line',
 'platform.errormessage:read',28,'PLATFORM');
