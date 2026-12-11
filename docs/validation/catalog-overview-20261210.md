# 业务对象目录概览验收 2026-12-10

本轮只调整 BusinessObjectManagement.vue 平台详情和 en、zh-CN 文案。复用 PageHeader、AppIcon、Element Plus、TabbedDetailTemplate。已有工作区其他差异不在本轮验收范围。未改后端、依赖、数据库、配置或权限，不需要契约升级或数据迁移。

## 真实页面
Chrome 已登录 localhost:8848/#/platform/business-objects，目录进入入仓通知单 BulkInboundReceipt v3。1672px 验收视口显示三组导航、两列四卡、四列统计和独立对象信息入口。事实字段 7、操作契约 2、已授权租户 2、已启用入口 2。管理授权进入租户授权，标题计数 2。另观察到能力关联和生命周期真实数据。未修改租户授权或入口状态。

|实际计算样式（px）|现有设置|临时切换 CSS 变量|
|---|---|---|
|management-page.main-content 左上坐标|218,93|223,98|
|外边距 / 统计卡边框 / 圆角|8 / 1 / 8|13 / 1 / 11|
|统计卡 body 内边距 / 快捷区 gap|8 / 2|15 / 17|
|双列单列宽度 / 宿主与统计横向溢出|603 / 0|568.5 / 0|

样式来自应用壳 --app-page-gap、--app-card-radius、--app-content-padding、--app-section-gap 和 Element Plus 边框。未保存测试偏好。应用壳和用户 2px 间距保留，视觉密度高于参考图。Vite build 通过，operation.test.ts 13/13 通过，含撤权、能力读取失败及切换账号。git diff --check 指定前端文件通过。

## 声明同步
- D01 对象仍为平台 BusinessObject，入仓通知单仅为查看样本。D02 未增操作，复用 relationships、grant 等。
- D03 原目录路由和 API 不变，仅页内切换。D04 复用平台准入和 v-operation，未新增授权判断。
- D05 无新增行查询，沿用已授权数据。D06 仅展示既有对象元数据和数量，未增加字段投影。
- D07 工作流、打印和交互协议未改。D08 fields、operations 取数组长度，租户按 enabled，入口按候选与 relationships 匹配。
- D09 无发号改动。D10 仅目录展示，沿用既有读取，不增执行端口。
- D11 无新写入、事务和生命周期变化。D12 部分通过，浏览器控制两次中断，未确认移动及深色、其余快捷入口和统计跳转、弹层、相邻路由及嵌入表格样式、受限账号端到端反例。不可标记完整验收。

## 租户授权页补充复核

本轮改动为平台目录的 governance 面板和两种语言。复用 ManagedDialog、VxeTable、ElAlert、状态标签与原收回确认。只列 enabled 有效授权，概览和表头共用 activeGrants。候选范围从原 tenants 排除有效授权，收回后可再次选择。未更改真实授权。

- D01、D02 归属仍为 BusinessObject.grant，无新增对象及操作。D03 原页面及 grant、grants 读写接口不变。D04 入口、提交和收回均使用原 v-operation。D05、D06 复用原服务端返回的租户范围和名称，前端过滤只用于排除重复选择。
- D07、D08 不增能力或事实字段。D09 不涉及编码。D10 仍由 props.api.grant 提交并由 grants 回读。D11 收回保留原二次确认，未改事务、已发布绑定、版本及迁移。D12 本次差异无需修改 Provider，未新增权限、表、系统配置或依赖。
- Vite build 50.73s 通过，菜单模块存在静态与动态导入并存警告。localhost:8848 新版组件资源 HTTP 200。git diff --check 通过。Node 从组件提取 computed 和 grant，使用 Vue ref 与隔离 API 检查有效计数、取消、重复、忙碌、授权、收回、再授权、候选为空及双语键，均通过。
- 前述概览页的浏览器结果不覆盖本轮授权面板。新面板实际计算样式、移动端和主题、真实授权写入及低权限账号反例尚未验证，未完成交付验收。

## 页面入口面板复核

平台 pages 面板合并声明表和控制表，租户端保留声明表。沿用 VxeTable、ManagedDialog、AppPagination 与授权页卡片样式。按 operationId 去重，优先 candidates，主操作及别名仅声明时只读。筛选后十条以内不显示分页。详情保留权限码、兼容操作和启停影响说明。

- D01、D02 仍为 BusinessObject.relationships 和 BusinessObject.control，详情只读现有响应。D03 原目录路由、page-controls PUT 不变。D04 控制按钮保留 v-operation，只为服务端候选显示。D05、D06 仍用原授权读取范围和原表字段，不新增数据投影。
- D07、D08 未修改能力、事实和契约。D09 不涉及编码。D10 沿用 controlEntry 和 controlPage。D11 保留原因校验、revision 和服务器回读，无新增配置、表、版本及迁移。D12 不需修改 Provider。
- Vite build 42.29s 通过，localhost:8848 对应 JS 返回 200。git diff --check 通过。Node 提取组件计算逻辑测试中英文名称、路径、方法与接口、权限码、空结果、清空、别名去重、候选可控标识及双语键通过。
- 内置浏览器访问目录跳转 login?reason=expired。实际面板视觉、布局继承、移动及主题、弹窗和分页交互、受限账号与启停联调尚未验收。未发送启停请求。

## 权限声明面板复核

按参考图将 dataAccess 分为权限依据、操作范围、字段保护三张卡片，复用 el-card、VxeTable、InfoHint 和 el-tag。平台单资源省略重复资源列，多资源及租户端保留。共享详情的租户端也采用卡片和保护方式标签。条件字段在有声明时显示完整表格。

- D01 目录 BusinessObject，样本 BulkInboundReceipt v3。D02、D03 不增加操作、路由、API。D04 不改变准入，仅展示原 guarded 标识。D05 复用 scopeResources、accessOperations、conditionFields，保留父资源、业务归属、条件适用操作。D06 只显示 protectedFields 的元数据，不读取受保护业务值。
- D07、D08 原能力与事实契约不变。D09 无编码或发号。D10 原目录只读接入不变。D11 无生命周期、事务、依赖、配置、表或迁移变更。D12 比对前端展示和中英文文案，无需更新 Provider 或版本。Node 运行现有计算逻辑，空声明、父子资源、条件、多个保护方式、标准门禁区分及语言键通过。
- Chrome 真实目录用对象编码精确查询。入仓通知单显示 warehousing.inbound，issue、update 均为当前租户全部、已声明范围。条件字段未声明。noticeNo 原文只读，driverName、driverPhone、driverIdNumber 显示脱敏、隐藏及原文只读。另核对入库单多操作场景。
- 954px 分屏初测发现前两表横向滚动，调整最小列宽后复测三表完整。真实 management-page.main-content 左上角 (62,93)，外边距 8px，卡片边框 1px、圆角 8px、内边距 8px、gap 2px。临时切换 --app-page-gap、--app-card-radius、--app-content-padding、--app-section-gap 后坐标 (67,98)，对应 13、11、15、17px，边框仍 1px，宿主和首表横向溢出均为 0。未写入用户偏好。
‐ 深色初测发现表头过亮及标题偏暗，改为主题背景混色和主题文字后，Chrome 复核深色三表均可读。390px 内嵌视口宿主无横向溢出，导航和表格独立横滚。最终 Vite build 51.48s、git diff --check 通过。已恢复原标签至新版权限声明。未验证受限账号后端反例、租户端工作台及相邻路由坐标，未标记完整交付。

## 操作契约面板复核

BusinessObjectManagement.vue 共享操作契约区域复用 catalog-panel、VxeTable、Element Plus 输入框、标签与描述列表。中英文文案同步。平台和租户端均采用新展示，不新增路由、配置、库或表。

- D01、D02 沿用 BusinessObject 目录和已有对象操作，样本为 BulkInboundReceipt v3。D03 原详情内 operations 页签，筛选和展开均为本地只读操作。D04、D05 原平台和租户准入及服务端范围不变。D06 仅取声明的输入键，不展示业务值。
- D07、D08 读取原 interaction 和 capabilities，保留服务、完成方式、引用、用途、数据契约和版本、输入、结果。D09 无发号。D10 未增执行端口或请求。D11 无发布、版本、事务及迁移变化。D12 展示差异无需修改 Provider。未测试低权限账号、租户工作台、独立分屏宽度和相邻路由坐标，未标记全部门禁通过。
- 生产构建 51.31s，git diff --check 通过。Node 提取组件计算逻辑验证空对象、中英文、能力引用、权限、清空、字段键以及双语键通过。
- Chrome 实际路由分别经概览和侧栏进入。交互契约 2 条，搜索 update 仅编辑入仓通知 1 条，清空恢复 2 条。展开 issue 可见 inboundNoticeApproval、inbound.notice.approval v1、noticeNo 和 REJECTED、APPROVED。390px 深色视口搜索框换行，表格局部滚动，页面无横向溢出。
- management-page.main-content 左上坐标 (218,93)，外边距 8px，卡片边框 1px、圆角 8px、内边距 8px、区块间距 2px。临时调整 --app-page-gap、--app-card-radius、--app-content-padding、--app-section-gap 后坐标 (223,98)，依次为 13、11、15、17px，边框仍为 1px。桌面宿主和表格横向溢出均为 0，未更改用户偏好。

## 对象关系面板复核

共享详情 relations 页签复用 catalog-panel、VxeTable、el-tag、el-input、el-empty，拆分跨对象关系和资源层级。两个搜索条件相互独立，切换对象时重置。
- D01、D02 复用 BusinessObject 目录读取，样本为 BulkInboundReceipt 和 BulkInboundTask，不新增操作。D03 页面内展示，不新增路由、请求或可写配置。D04 名称仅从当前可见目录查找，保留关系原始版本，未修改统一准入。D05 按原 scopeResources 在同管理域回填父资源，未改变行范围。D06 仅展示声明元数据，不读取记录值。
- D07、D08 沿用 relations 和 dataAccess，无契约或能力变更。D09 不涉及发号。D10 原 objectRelations 仍直接供编排使用，展示筛选不修改执行输入。D11 不改变写入责任、撤销、版本或事务，无表、配置、依赖、迁移变化。D12 不需更新 Provider。Node 提取实际计算属性验证空集合、可见名称、版本保留、授权操作检索、父资源匹配、独立筛选及双语键通过。Vite build 58.71s，git diff --check 通过。
- Chrome 真实目录查询入仓通知单 v3，目标为入库作业 v2，派生、多个、可选，操作 BulkInboundTask.create_from_notice，键 noticeId，撤销保留历史。租户资源 warehousing.inbound 无父级。关系检索无匹配时 1→0，资源仍为 1，清空回到 1。management-page.main-content 坐标 (218,93)，外边距 8px、卡片边框 1px、圆角及内边距 8px、gap 2px，宿主与关系表无横向溢出。
- 重新连接 Chrome 后核实临时切换 --app-page-gap、--app-card-radius、--app-content-padding、--app-section-gap，坐标 (223,98)，依次 13、11、15、17px，边框 1px，宿主无横向溢出。深色桌面和 390px 视口已检查，窄屏表格内部横滚，搜索框换行。测试标签已关闭。未单独验证租户端、低权限账号、相邻路由或真实无关系对象，未标记完整交付。

## 生命周期面板复核

共享详情 lifecycle 页签复用 catalog-panel、VxeTable、InfoHint、el-tag、el-empty。回执和终态使用中性与主题标签，不以颜色推断成功或失败。原始 transitions 继续供设计提案引用，检索仅作用于 lifecycleRows。
- D01、D02 平台 BusinessObject 目录既有操作，入仓通知单为只读样本。D03 无新增页面路由或 API。D04、D05 沿用原目录准入及服务端返回范围。D06 只展示操作名称和已有标识、能力引用、回执及终态，无记录值。
- D07、D08 复用 interaction.capabilities.outcomes 和 outcomeStates，未增加协议或字段。D09 不涉及发号。D10 仍由 declaredOutcomes 读取，不增执行入口。D11 未声明终态显示未声明，不修改状态机、回调、事务或版本。D12 仅展示及双语文案，无 Provider 或迁移变更。
- declaredOutcomes.test.ts 三项通过。Node 提取计算属性验证中英文、操作编码、引用、回执、终态、未声明、无匹配和清空，原始数据未改变。Chrome 实际目录进入入仓通知单 v3，REJECTED 对应 CANCELLED，APPROVED 对应 ISSUED。输入 issued 仅剩 1 条，清空恢复 2 条。分屏初测发现能力引用末字母换行，重新分配列宽。
- 最终 Vite build、vue-tsc --noEmit、git diff --check 通过。954px 分屏复测 inboundNoticeApproval 已完整单行显示。management-page.main-content 坐标 (62,93)，外边距 8px，卡片边框 1px、圆角 8px、内边距 8px、gap 2px。临时切换 --app-page-gap、--app-card-radius、--app-content-padding、--app-section-gap 后坐标 (67,98)，依次 13、11、15、17px，边框仍为 1px。390px 深色视口搜索框换行，表格局部横滚，宿主无横向溢出。已移除临时测量入口。租户端、受限账号、相邻路由及无声明真实对象未单独验收。

## 开发与检查面板复核

共享 checks 面板复用 catalog-panel、el-form、el-alert、el-input、el-tag、VxeTable。平台直接提供临时开发提案和 JSON 预览，租户端先展示检查和依赖结果。取消关联对象同步清空隐藏映射。复制只响应按钮，不自动写剪贴板。
- D01、D02 沿用 BusinessObject 目录及 readiness 操作。D03 沿用原页面和请求，本地预览与复制不增加 API。D04 保留租户端条件及 BusinessObject.readiness 指令。D05 仅在原授权目录中选取关联对象。D06 预览为原提案的字段键和声明元数据，不读取记录内容。
- D07、D08 继续使用原 transitions 和 proposal，不改变能力或数据契约。D09 无发号。D10 仍由 inspectReadiness 读取，不新增执行入口。D11 不保存、不发布、不调用目标操作，无事务、配置、迁移或版本改变。D12 无 Provider 变更。Vite build 56.18s、vue-tsc --noEmit、git diff --check 通过。Node 隔离验证字段重名、类型不匹配、映射不完整、清空目标、复制文本与预览一致及双语键通过。
- Chrome 真实目录 BulkInboundReceipt v3 在开发与检查中输入 noticeNo 出现重名警告，预览新增 extension，清空恢复仅对象和版本。management-page.main-content 坐标 (218,93)，外边距 8px、卡片边框 1px、圆角 8px、内边距 8px、gap 2px，表单两列各 718px。临时调整 --app-page-gap、--app-card-radius、--app-content-padding、--app-section-gap 后坐标 (223,98)，依次 13、11、15、17px，边框 1px。390px 深色视口为单列 287px，宿主和表单无横向溢出。未写入系统偏好，已关闭并移除测量页。
- 未实测系统剪贴板、租户端检查、受限账号及相邻路由，未标记全量验收。

## 数据模型面板复核

共享 model 页签沿用 catalog-panel、VxeTable、el-tag、el-input、el-empty。列序为字段名称、字段标识、类型、单位；缺少单位显示破折号。无声明与搜索无匹配分开呈现。
- D01、D02 归属原 BusinessObject 目录，样本为 BulkInboundReceipt v3，无新增操作。D03 原详情页内检索，不增加页面、路由或 API。D04、D05 保留既有准入和授权目录范围。D06 只展示字段元数据，不读取记录原值。
- D07、D08 使用原 Descriptor.fields，不修改能力、字段契约或提案输入。D09 无发号。D10 原目录读取，无新增执行端口。D11 无写入、配置、依赖或数据库变更。D12 无 Provider、版本或迁移调整。Vite build 59.80s、vue-tsc --noEmit 和指定路径 git diff --check 通过。Node 提取实际计算属性验证空对象、中英文、大小写、类型、单位、空单位、清空和原数据不变，双语键通过。
- Chrome 实测入仓通知单 7 项，not-a-field 显示 0 和无匹配说明，清空恢复 7，driver. 筛选出 3 项。management-page.main-content 坐标 (218,93)，外边距 8px、边框 1px、圆角及内边距 8px、gap 2px。临时切换 --app-page-gap、--app-card-radius、--app-content-padding、--app-section-gap 后坐标 (223,98)，对应 13、11、15、17px，边框仍 1px。桌面无横向溢出。390px 深色视口搜索框换行，长字段标识可折行，表格内部横滚，宿主无横向溢出。临时标签和测量页已清理。
- 未单独核验租户端、低权限账号、相邻路由及真实无字段对象，未标记完整交付。

## 能力关联面板复核

共享 capabilities 页签复用 catalog-panel、VxeTable、InfoHint、el-input、el-tag 和 el-empty。编码声明与通用能力分别计数，平台隐藏无操作列，租户保留实例、渲染器状态、配置导航及原编码配置组件。
- D01、D02 沿用 BusinessObject 目录读取，不增操作。D03 原页面内筛选，无新增路由、请求。D04、D05 仅使用当前授权目录和现有 instanceReferences，平台不解析租户实例。D06 仅展示已有元数据，不读业务值。
- D07、D08 保留原能力目录匹配键、引用操作与对象版本、契约版本。D09 读取 codingFields 和原字段名称，不改编码器、长度或发号。D10 原配置导航与运行接入未改。D11 不改事务、绑定、部署、依赖或版本。D12 展示差异无需更新 Provider 或迁移。
- Vite build 57.82s、vue-tsc --noEmit、git diff --check、capabilityDirectory.test.ts 3/3 通过。Node 隔离验证操作名、服务中英文、契约、消费者、空结果及平台实例隔离。
- Chrome 真实目录 BulkInboundReceipt v3 展示 1 条编码声明 noticeNo，最大 64 字符，审批流程和编码规则共 2 项，契约 v1，引用对象 @3。搜索编码规则剩 1 项，无匹配显示 0 和提示，清空恢复 2 项，编码声明始终 1 条。
- management-page.main-content 左上 (218,93)，外边距 8px、卡片边框 1px、圆角及内边距 8px、gap 2px。临时切换 --app-page-gap、--app-card-radius、--app-content-padding、--app-section-gap 后为 (223,98)，依次 13、11、15、17px，边框 1px。390px 深色视口搜索框换行，表格局部横滚，宿主无横向溢出。已清理测量页。未单独实测租户端配置、打印实例、受限账号及相邻路由，未标记完整交付。

## 目录详情全局样式统一复核

对照 PartnerEditor.vue、templates.css 和 vxe-theme.css。保留 TabbedDetailTemplate master-data 与 PageHeader，移除本地返回按钮、图标定位、额外页头内边距、重复大标题和强制表头背景。统一使用 detail-section-title 与 detail-section-heading；分组导航保留 aria-current，右侧容器标注当前分区。共享页头使用编码及版本，平台另从原目录行读取启用状态。未修改全站公共样式。
- D01、D02 沿用 BusinessObject 目录和既有操作。D03 不新增路由或 API。D04、D05 仅匹配授权目录返回的当前对象，缺少记录不推断停用。D06 状态来自列表已有字段，不展示业务记录。D07、D08 协议和数据契约未变。D09 不涉及发号。D10 保留原入口与关系读取。D11 无状态写入、配置、迁移或版本变化。D12 展示差异无需更新 Provider。Vite build 55.21s、vue-tsc --noEmit、git diff --check 通过。
- Chrome 分屏真实入库单 BulkWarehouseReceiptOrder v1 显示未启用，与目录一致。概览、权限声明、数据模型实测主标题 20px、分区标题 15px，表头单元格背景透明，继承公共表格底色。management-page.main-content 坐标 (62,93)，外边距 8px、边框 1px、圆角及内边距 8px、区块 gap 2px。临时切换 --app-page-gap、--app-card-radius、--app-content-padding、--app-section-gap 后坐标 (67,98)，对应 13、11、15、17px。390px 深色视口页头换行，操作靠右，表格内部滚动，宿主无横向溢出。未保存测试偏好，临时页已清理。
- 未逐页复测其余分区、租户工作台、受限账号和相邻路由坐标，未标记全量验收。

## 平台业务对象目录十个详情分区逐页复核（2026-12-10）

Chrome，localhost:8848/#/platform/business-objects，畅联 admin，样本为已启用的入仓通知单 BulkInboundReceipt v3。手动依次进入每个分区，临时同源测量页读取实际 DOM 和计算样式。每页覆盖 1024×768 深色、390×844 系统偏好（本机浅色）、1440×900 浅色，每种视口分别临时注入 --app-section-gap 0、8、24px。共 90 次，非全排列。未修改账号偏好，测量标签及临时文件已清理。

| 分区 | 实际分区标题 | 检查通过 | 表头 |
|---|---|---:|---|
| 概览 | 对象统计 | 9/9 | 无表格 |
| 租户授权 | 已授权租户 | 9/9 | 全局 |
| 页面入口 | 已接入页面入口 | 9/9 | 全局 |
| 数据模型 | 业务事实字段 | 9/9 | 全局 |
| 能力关联 | 编码能力声明、通用能力 | 9/9 | 全局 |
| 操作契约 | 交互契约 | 9/9 | 全局 |
| 对象关系 | 跨对象关系、资源层级 | 9/9 | 全局 |
| 生命周期 | 回执与业务终态 | 9/9 | 全局 |
| 权限声明 | 权限依据、操作范围、字段保护 | 9/9 | 全局 |
| 开发与检查 | 开发提案、提案预览 | 9/9 | 无表格 |

### C07 实测依据

- 对照 PartnerEditor.vue 使用的 TabbedDetailTemplate master-data、PageHeader 和 templates.css。每页仅一个 20px 页头 h1，分区 detail-section-title 为 15px、600，主题色标记沿用公共样式。页头顶部内边距 0，手机返回按钮高度至少 44px。
- 宿主 .management-page.main-content 的 margin-top 为 8px。桌面与分屏左上坐标 (218,93)，手机稳定后 (8,93)。数据模型由分屏切到手机时短暂采到 (31,93)，随应用壳侧栏收起恢复 (8,93)，未发现持续错位。
- 每张 catalog-panel 和 catalog-stats 的上边框 1px、圆角 8px、body 顶部内边距 8px。导航圆角和顶部内边距均为 8px。object-studio、主内容列及 catalog-panel body 的 gap 按设定分别为 0/8/24px，未带动外边距或内容内边距改变。页面、布局网格和卡片正文无额外横向溢出（容差 1px），表格内部滚动不计入页面溢出。
- 逐页取首个分区标题、卡片和首个表头 wrapper 计算色，标题与页头同色。浅色及本机系统偏好为 #323539 / #ffffff / #f4f4f5，深色为 #f2f2f2 / #1c1e23 / #242424。表格沿用 vxe-theme.css。概览及开发与检查无表头。
- 当前抽样下未发现需单页覆盖的差异。本轮仅复核与留证，不修改业务代码。D01–D12 沿用上节，未改变对象、操作、权限或契约。分区为平级导航，无树或独立全屏表格。未覆盖其他对象、租户端、受限账号、弹窗内部、展开行及独立相邻路由同时测量。本次结论仅覆盖上述详情主视图，未替代业务安全或全站交付验收。

## 平台目录弹窗逐项复核

本次检查平台业务对象目录，能力目录是列表切换，租户业务配置工作台不是本路由。对象信息从小浮层改用 ManagedDialog，入口详情改无边框单列，沿用公共标签文字、长值换行和区块间距；授权表单取消末项冗余外边距，无候选不显示提交按钮。启停、收回确认标题包含动作及对象名或租户名，离开提案标题与返回入口一致。审计保留全站 ManagementTable 和 RecordAuditDetails 模板，不修改其他页面。

### 测量方法与边界

Windows 锁屏导致已登录 Chrome 无法激活。在独立本地测试站点挂载实际 BusinessObjectManagement、ManagementTable、ManagedDialog、全局样式和中文语言文件。隔离样本仅提供读取数据，测试指令仅用于显示按钮，无写入接口，不构成权限或真实账号验收。样本分类 DOCUMENT 不属于生产分类枚举，显示原始翻译键，仅用于长文本边界，未验证真实分类文案。生产构建 49.72s、vue-tsc --noEmit、git diff --check 通过。

| 弹层 | 1440×900 浅色 | 1024×768 深色 | 390×844 系统浅色 | 交互证据 |
|---|---:|---:|---:|---|
| 审计信息 | 520 | 520 | 358 | 4 项审计信息，最大化覆盖 1440/1024/390，关闭返回列表 |
| 对象信息 | 520 | 520 | 358 | 名称、编码、状态、模块、分类、版本，关闭 |
| 授权租户 | 480 | 480 | 358 | 初始授权禁用，下拉排除已授权项，取消 |
| 页面入口详情 | 680 | 680 | 358 | 长接口路径、权限码、说明，关闭 |
| 启用对象 | 420 | 420 | 358 | 标题含对象名，取消 |
| 停用对象 | 420 | 420 | 358 | 提示在途流程，取消 |
| 收回配置权 | 420 | 420 | 358 | 标题含租户名，取消 |
| 启用入口 | 420 | 420 | 358 | 管控原因输入，取消 |
| 禁用入口 | 420 | 420 | 358 | 管控原因输入，取消 |
| 返回目录丢弃提案 | 420 | 420 | 358 | 取消后读取输入值仍为 demoField |

宽度单位 px。三档分别临时使用 0、8、24px 区块间距。30 组窗口均在视口内，正文 scrollWidth 与 clientWidth 差值 0。ManagedDialog 标题 18px/600，浅色文字 #323539、背景 #fff，深色文字 #f2f2f2、背景 #1c1e23。正文桌面 16px 20px，手机 16px，圆角 8px，标题按钮高度 32/44px，最大化圆角 0。6 个 Element Plus MessageBox 使用全站确认模板，标题 18px/400，文字随主题，标题区透明、圆角 4px，不强制套用业务窗标题栏。辅助菜单检查了分类、状态、密度、列设置、固定列和租户选择。目录列表导出因无可导出列禁用，不放宽导出限制。未逐项检查提示气泡、能力目录引用下拉及导出、分页菜单、拖拽和手动缩放。

D01、D02 复用 BusinessObject 目录读取、state、grant、control 和原审计数据。D03 无新路由或接口。D04 保留 v-operation、原确认及原因校验。D05、D06 沿用已返回目录范围和字段，无额外读取。D07、D08 未修改能力与契约。D09 不涉及编码。D10 原执行调用不变。D11 未改事务、版本及配置。D12 展示调整无需 Provider 或迁移更新。真实路由 C07、低权限反例、实际写入未验证，未标记完整交付。
