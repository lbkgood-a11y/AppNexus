# 业务对象接入检查适用性复核 · 2026-12-10

本记录替代 tenant-layout-20261210.md 中旧的检查计数，仅适用于此次检查规则变更。

## 规则与范围

- G01、G02 通过。所有租户对象走 BusinessObjectService.readiness。复用原 Provider、InteractionContract 和 ObjectExecutionService 的命令优先规则，无名称例外。仅调整只读诊断，不代替业务执行或授权。
- G03、G05 通过。manage 先核对租户管理身份和对象授权，按可信租户查询快照。ReadinessTest.deniedBeforeReadingState 验证未授权不读开关和快照。无业务原文、条件值或新敏感字段。
- G04 通过。真实 local 8080 + 8848，Chrome 畅联租户管理员，工作台概览及检查与发布读取同一 API，见下表。未发起保存、发布、审批或打印。
- G06 通过。Maven 离线构建 :monolith-app -am package -DskipTests 成功。另跑 :platform-business-object -am test 共 24 项含 7 项 ReadinessTest。:backend-architecture-tests -am test 指定 BusinessObjectPageRegistrationTest 4 项、PackageDocumentationTest 1 项以及相同 7 项复跑，全部通过。本地日志 .local/readiness-tests-final.log、readiness-gate.log、readiness-package.log。业务对象模块 Vitest 6 文件 25 项、vue-tsc --noEmit --skipLibCheck、admin Vite build、git diff --check 通过。
- G07、G08 通过。Check.status 新增兼容字段，旧 ready 只有通过才为真。新客户端可读旧布尔值，旧客户端不认识不适用，需同步刷新。已使用原本地配置重启 readiness-app.jar，静态资源 index-BKIxUuEy.js，保留旧 application.jar 和入口备份。未部署生产环境。
- G09 见以下声明同步复核。工作区另含此前租户布局、编码及编排概览改动，未回退。

## 真实结果

|对象|原计数|新计数|不适用|核对结果|
|---|---|---|---|---|
|BusinessPartner v8|10/15|10/10|5|五行均为平台通过、入口通过、绑定不适用|
|BulkInboundReceipt v3|6/7|6/6|1|编辑免绑定，提交审批仍检查发布绑定及兼容流程版本，两项均通过|
|Account v2|20/75|20/45|30|平台停用的 25 项仍未通过，排除 25 个绑定、5 个无页面项|

## 声明同步与专项门禁

- D01–D03、C01 沿用 BusinessObject v7 唯一声明及 BusinessObject.readiness，GET /api/business-objects/{type}/readiness，页面 /business-objects/workbench。未改业务操作、入口或权限，所有被检对象仅消费原声明。
- D04–D06、C02、C03 维持 business.object.configuration:manage 和管理域。无新增业务行查询、行范围或受保护字段，行及字段策略变更不适用。
- D07、C10 通过。类型化命令优先且核对处理器输入类型。空能力为专用 API，非用户触发不要求用户绑定。显式 BUSINESS 仍需绑定。只检查有效绑定选中的工作流、打印及渲染依赖；单测覆盖无服务端口和未选服务。未真实断开外部服务。
- D08、C06、C09 通过。使用租户 publishedConfigurationState 及 descriptorVersion 校验发布版本。支持主入口或别名；以原始声明识别无入口，禁用覆盖不改变适用性。Check.status 为只读诊断扩展，不改变操作版本、安全语义或事实结构，不需业务对象升级及迁移。只有 NOT_APPLICABLE 排除，PENDING_CONFIGURATION、FAILED、UNCHECKED 留在分母。空分母不显示成功。
- D09 编码字段为可选编码协助，原契约无强制发号标志，编码绑定仍在配置明细展示，不增加通用绑定要求。可选编排同理，不推断必填。
- D10、D11、C04、C05 运行执行、写入、事务、审计、幂等、数据库结构均不变。无新增表、迁移或配置项。C08 无新包或模块，测试在原应用执行测试包中。
- D12 复核后端契约、服务、前端 API 类型、统一汇总函数、状态标签、中英文文案和测试差异。未逐对象遍历全库，未覆盖生产部署、全部外部故障或真实越权登录，不能以通过率代替业务执行验收。

## C07 实际布局

真实路由 /#/business-objects/workbench?type=BusinessPartner，隔离容器临时切换全局样式变量并恢复，不保存账号偏好。概览和检查表各测 9 组。DOM 宿主 management-page.main-content，复用 TabbedDetailTemplate、Element Plus 卡片及 app-status-tag。区块使用 --app-section-gap，页面和卡片使用全局间距、圆角变量及主题边框。无树形区和独立全屏检查视图。

|视口与主题|设置及实际 gap px|外边距 / 卡片边框 / 圆角 / 内边距 px|表格边框 / 圆角 px|宿主横向溢出 px|
|---|---|---|---|---|
|1440×900 浅色|0、8、24 一致|8 / 1 / 8 / 8|0 / 0|0|
|1024×768 深色|0、8、24 一致|8 / 1 / 8 / 8|0 / 0|0|
|390×844 系统|0、8、24 一致|8 / 1 / 8 / 8|0 / 0|0|

验收容器已移出预览静态目录。未单独采集 Vue 控制台告警或全站全屏模式，未做完整交付签核。
