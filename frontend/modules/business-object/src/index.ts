/** 代码发布的数据权限声明，只用于目录回显。 */
export interface ObjectDataAccess {
  scope?: "TENANT"|"PLATFORM";
  resources: {resource:string;parentResource?:string;nameZh:string;nameEn:string;fields:{field:string;nameZh:string;nameEn:string;modes:string[]}[]}[];
  dimensions: {field:string;nameZh:string;nameEn:string;operators:string[];source?:string;dictionary?:string;operationCodes?:string[];parameters?:string[]}[];
  operationScopes: Record<string,string[]>;
  otherDomain?: ObjectDataAccess | null;
  /** 构建声明的标准主档接入，不代表其他入口或测试环境均通过。 */
  standardCrud?: {ownershipField:string;operations:string[]} | null;
}
/** 业务对象管理公开类型；不暴露身份输入，租户上下文由应用 HTTP 层附加。 */
export interface Descriptor {
  objectType: string; nameZh: string; nameEn: string; module: string; version: number;
  /** 业务对象性质，与审批和打印能力独立。 */
  category: "MASTER_DATA"|"TRANSACTION"|"CONFIGURATION"|"LEDGER"|"SYSTEM";
  /** 同一对象的现有权限声明，旧契约缺省或空。 */
  dataAccess?: ObjectDataAccess | null;
  /** 同一业务声明中实际接通的编码字段；空数组时不展示配置入口。 */
  codingFields?: {field:string;operationCode:string;maxLength:number}[];
  fields: { key: string; nameZh: string; nameEn: string; type: string; unit: string }[];
  operations: {operationCode:string;nameZh:string;nameEn:string;permissionCode:string;operationId:string;interaction:{code:string;version:number;objectType:string;operationCode:string;trigger:string;capabilities:{service:string;completion:string;reference:string;purpose:string;dataContract?:string;dataVersion?:number;fields:unknown[];outcomes:string[];outcomeStates?:Record<string,string>}[]};pageOperation?:PageOperation;aliases?:{operationId:string;pageOperation:PageOperation}[]}[];
}
/** 构建登记的真实页面入口，管理端不能录入任意地址。 */
export interface PageOperation {pageKey:string;pagePath:string;nameZh:string;nameEn:string;method:string;apiPath:string}
/** 代码登记的入口及平台启停投影；不能通过客户端新增页面或接口。 */
export interface PageRelationship {operationCode:string;operationId:string}
export interface PageRelationshipEditor {revision:number;relationships:PageRelationship[];candidates:{operationId:string;compatibleOperationCode:string;permissionCode:string;pageOperation:PageOperation}[]}
/** 每条绑定全部条件满足，绑定间要求唯一匹配，version 为具体流程发布版本。 */
export interface Binding {
  id: string; name: string; definitionId: string|null; definitionVersion: number;operationCode:string;service:'BUSINESS'|'WORKFLOW'|'PRINT';operationId:string;sceneCode?:string|null;
  conditions: { field: string; operator: string; value: string }[];
}
/** 业务对象在平台目录与租户配置中的治理层级。 */
export type GovernanceTier = 'SYSTEM_RESOURCE' | 'BASIC_BUSINESS_OBJECT' | 'CONFIGURABLE_BUSINESS_OBJECT';

/** 业务对象声明的租户可装配能力编码（由服务端纯契约推导）。 */
export type ConfigurableCapability = 'WORKFLOW' | 'PRINT' | 'BUSINESS' | 'CODING' | 'CREATION' | 'LINK';

/** 平台目录视角下的全部能力筛选编码（在可装配能力外补充数据与字段权限标识）。 */
export type CatalogCapability = ConfigurableCapability | 'DATA_ACCESS';

/** 平台目录列表的治理聚合摘要（不含租户配置正文）。 */
export interface GovernanceSummary {
  grantCount: number;
  totalEntryCount: number;
  disabledEntryCount: number;
}

/** 租户业务配置工作台列表的对象配置进度状态。 */
export type ConfigurationStatus = 'UNCONFIGURED' | 'DRAFT_PENDING' | 'CONFIGURED';

/** 租户业务配置工作台列表的当前租户配置状态摘要。 */
export interface ConfigurationSummary {
  publishedVersion: number;
  publishedBindingCount: number;
  draftBindingCount: number;
  hasDraftChanges: boolean;
  encoderCount: number;
  enabledEncoderCount: number;
  creationEnabled: boolean;
  activeOperationPlanCount: number;
  linkMode: 'OFF' | 'ON' | 'AUTO';
  status: ConfigurationStatus;
}

/** 租户不可变历史发布快照，供对比差异与恢复为新草稿（不覆写历史版本）。 */
export interface PublishedSnapshot {
  audit?: import("@appnexus/ui").RecordAudit;
  version: number;
  descriptorVersion: number;
  compatible: boolean;
  createdAt: string;
  bindings: Binding[];
}

/** 平台目录返回的业务对象字段模型与操作读写上限（仅平台治理可见，不向租户暴露内部表列）。 */
export interface ObjectFieldModel {
  fields: Record<string, { type: string; source: string }>;
  operations: Record<string, { readable: string[]; writable: string[] }>;
}

/** 目录列表行投影；governanceTier、tenantConfigurable 与 capabilities 由服务端依据声明自动推导。 */
export interface CatalogRow {
  audit?: import("@appnexus/ui").RecordAudit;
  descriptor: Descriptor;
  enabled: boolean;
  revision: number;
  relations?: ObjectRelation[];
  governanceTier?: GovernanceTier;
  tenantConfigurable?: boolean;
  capabilities?: ConfigurableCapability[];
  governanceSummary?: GovernanceSummary;
  configurationSummary?: ConfigurationSummary;
  fieldModel?: ObjectFieldModel;
}

/** 管理接口注入约定；写操作只执行一次，冲突由管理人员重载后处理。 */
export interface BusinessObjectApi {
  /** 只读装配状态，服务端按平台与租户管理域筛选可见引用。 */
  capabilities:()=>Promise<{code:string;version:number;owner:string;nameZh:string;nameEn:string;state:string;
    references:{type:string;version:number;operation:string;contract:string;contractVersion:number}[]}[]>;
  /** 复用仓储列表授权，按通知单号取候选。工作台只保留单号和读取原单所需的内部键。 */
  noticeOptions:(number:string)=>Promise<{noticeId:string;documentNo:string}[]>;
  /** 已授权触发器、版本、目标及脱敏投递状态。 */
  operationPlans:(type:string)=>Promise<OperationPlans>;
  /** 链路键只能从本租户授权的运行摘要取得，服务端逐节点重新鉴权。 */
  traceOperations:(type:string,trace:string)=>Promise<OperationTrace[]>;
  /** 每个来源操作单独发布，不能由浏览器投递业务事件。 */
  /** 同一来源对象的事务批次。缺省部分不更改，不自动重试。 */
  release:(type:string,input:{revision:number;bindings?:Binding[];creation?:CreationRule;operations:OperationPlan[];link?:LinkDraft})=>Promise<unknown>;
  publishOperations:(type:string,input:OperationPlan)=>Promise<unknown>;
  /** 只读取当前租户可用契约及最近十条创建规则快照。 */
  creationPlan:(type:string)=>Promise<CreationPlan>;
  /** 发布或停用一条规则，修订冲突必须由用户刷新处理。 */
  publishCreation:(type:string,rule:CreationRule)=>Promise<unknown>;
  /** 当前租户的扩展定义及最近五十条运行摘要。 */
  studio:(type:string)=>Promise<{definitions:StudioField[];runs:StudioRun[];target:string;
    /** 映射槽位按提供方声明排序，查询能力不代表已经获得读取权限。 */
    mappingKeys?:string[];lookupOperation?:string;prerequisiteOutcomes?:Record<string,string>}>;
  configureStudio:(type:string,input:Pick<StudioField,'fieldKey'|'fieldType'|'label'|'revision'>)=>Promise<unknown>;
  recordOptions:(type:string,record:string,supplementalOnly?:boolean)=>Promise<{options:{creatable:boolean;templates:{id:string;code:string;version:number}[];identities:string[]};definitions?:StudioField[];autoField?:string;restrictions:Record<string,string>;values:StudioValue[]}>;
  saveAttribute:(type:string,record:string,input:{fieldKey:string;value:string;revision:number;linkRevision?:number;arrival?:ArrivalInput},supplementalOnly?:boolean)=>Promise<{taskId?:string}>;
  runLink:(type:string,record:string,input:{revision:number;command:ArrivalInput})=>Promise<string>;
  /** 对象内编码器配置，只有已声明编码字段的对象才显示入口。 */
  codingRules:()=>Promise<CodingRuleRow[]>;
  saveCodingRule:(key:string,input:CodingRuleInput)=>Promise<unknown>;
  codingRuleOptions:(type:string)=>Promise<CodingRuleRow[]>;
  encoders:(type:string)=>Promise<EncoderRow[]>;
  saveEncoder:(type:string,key:string,input:EncoderInput)=>Promise<unknown>;
  readiness:(type:string)=>Promise<import('./readiness').ReadinessCheck[]>;
  pageRelationships:(type:string)=>Promise<PageRelationshipEditor>;
  controlPage:(type:string,revision:number,operationId:string,enabled:boolean,reason:string)=>Promise<PageRelationshipEditor>;
  catalog: () => Promise<CatalogRow[]>;
  activate: (type: string, revision: number, enabled: boolean) => Promise<unknown>;
  tenants: () => Promise<{ id: string; name: string }[]>;
  grants: (type: string) => Promise<{ tenant_id: string; enabled: boolean; audit?: import("@appnexus/ui").RecordAudit }[]>;
  grant: (type: string, tenant: string, enabled: boolean) => Promise<unknown>;
  configuration: (type: string) => Promise<{ audit?: import("@appnexus/ui").RecordAudit; revision: number; publishedVersion: number; bindings: Binding[]; publishedBindings?: Binding[]; publishedHistory?: PublishedSnapshot[] }>;
  workflows: (type: string,operationCode:string) => Promise<{ id: string; version: number; name: string }[]>;
  scenes:(type:string,operationCode:string)=>Promise<{id:string;code:string;name:string;dataContract:string}[]>;
  save: (type: string, revision: number, bindings: Binding[]) => Promise<unknown>;
  publish: (type: string, revision: number) => Promise<unknown>;
}

/** 审计字段仅由服务端返回，缺省表示历史未知。 */
interface StudioAudit {createdAt:string;createdBy:string|null;updatedAt:string;updatedBy:string|null;revision:number}
/** 租户不可变字段定义，保留键 _link 对应独立协作开关。 */
export type LinkDraft=Pick<StudioField,'fieldKey'|'fieldType'|'label'|'revision'>&{mapping?:Record<string,string>};
export interface StudioField extends StudioAudit {fieldKey:string;fieldType:string;label:string}
/** 原单授权后才能查看的补充属性。 */
export interface StudioValue extends StudioAudit {fieldKey:string;fieldValue:string}
/** 日志仅包含关联标识、目标和结果，不包含业务输入。 */
export interface StudioRun extends StudioAudit {requestId:string;targetOperation:string;resultCode:string}

/** 有序编码段；固定文本最多32字符，日期使用受控格式，流水宽度1–12位。 */
export interface CodingSegment {kind:"TEXT"|"DATE"|"SEQUENCE";value:string;width:number}
/** 编码日期和重置周期共同使用配置时区，审计仍以 UTC 返回。 */
export interface CodingRule {segments:CodingSegment[];reset:"NEVER"|"YEAR"|"MONTH"|"DAY";zoneId:string}
/** 对象字段绑定：revision=-1首次创建；ruleKey必填且ruleVersion>0，固定版本不自动升级；不含身份或审计。 */
export interface EncoderInput {revision:number;field:string;name:string;enabled:boolean;ruleKey:string;ruleVersion:number}
/** 只读审计来自当前配置读取权限，不额外查询账号目录。 */
export interface EncoderRow extends EncoderInput {encoderKey:string;createdBy:string|null;createdAt:string|null;updatedBy:string|null;updatedAt:string|null}

/** 规则版本不可变；revision=-1创建规则，其余值为当前最新版本号。 */
export interface CodingRuleInput {revision:number;name:string;rule:CodingRule}
/** 当前租户独立规则版本及服务端只读审计。 */
export interface CodingRuleRow {ruleKey:string;ruleVersion:number;name:string;rule:CodingRule;createdBy:string|null;createdAt:string|null;updatedBy:string|null;updatedAt:string|null}

/** 实际到场凭据只随明确确认的写入提交，禁止保存在浏览器或运行日志。 */
export interface ArrivalInput {requestId:string;templateId:string;identity:string;identifier:string}

/** 字段映射键为目标字段，值为已声明的来源字段。首次 revision 为 -1。 */
export interface CreationRule {
  revision:number;enabled:boolean;target:string;sourceVersion:number;targetVersion:number;
  mapping:Record<string,string>;codeSuffix:string;nameSuffix:string;
}
/** 目标契约只允许声明输入，层级、归属与映射均由服务端再次校验。 */
export interface CreationPlan {
  outputs:Record<string,string>;
  targets:{type:string;nameZh:string;nameEn:string;version:number;schema:{
    inputs:Record<string,string>;required:string[];parent:string;distinctCode:boolean
  }}[];
  history:(CreationRule & StudioAudit)[];
}

/** 分支键跨触发操作保持稳定，更新和启停只允许关联该键建立的目标。 */
export interface ActionBranch {
  stage:number;compensate:boolean;
  slot:string;field:string;operator:string;expected:string;target:string;action:string;targetVersion:number;
  mapping:Record<string,string>;codeSuffix:string;nameSuffix:string;
}
/** 来源操作的当前发布版本，首次发布使用 -1。 */
export interface OperationPlan {
  trigger:string;revision:number;enabled:boolean;sourceVersion:number;branches:ActionBranch[];
}
/** 租户可见的操作方案及最近五十次分支结果，不携带原单及目标字段原值。 */
export interface OperationPlans {
  /** 后台待办使用单层分支，旧接口可通过 arrival 标记识别。 */
  mode?:'PREPARATION'|'STANDARD';
  /** 服务端允许的最大分支数及阶段数，旧接口缺省分别为 8 和 4。 */
  maxBranches?:number;maxStages?:number;
  /** 服务端按实际执行端口返回的触发器，旧版本缺省时兼容原方案。 */
  triggers?:string[];
  arrival?:boolean;
  supported:boolean;outputs:Record<string,string>;
  targets:(CreationPlan['targets'][number]&{
    actions:string[];
    /** 目标提供方允许的局部更新字段，不从创建字段推断。 */
    updateInputs?:Record<string,string>;
    /** 原操作声明的只读投影，版本仅用于展示和识别，不替代服务端校验。 */
    nodes?:{operationId:string;action:string;contract:string;version:number;trigger:string;nameZh:string;nameEn:string}[];
    /** 到场分支对应的后台操作标识，仅解释运行依赖，不代表当前主体已获授权。 */
    runtimeOperation?:string;
    /** 仅用于新分支预填，已有规则的字段映射保持原样。 */
    defaultMapping?:Record<string,string>;
  })[];
  plans:(StudioAudit&{snapshot:OperationPlan})[];
  runs:(StudioAudit&{traceId?:string;stageNo:number;eventId:string;sourceOp:string;branchKey:string;targetType:string;targetOp:string;resultCode:string;attempts:number})[];
}

/** 两端均可见的有向关系，写入和撤销仍由对应业务对象校验。 */
export interface ObjectRelation {
  source:string;sourceVersion:number;target:string;targetVersion:number;direction:'IN'|'OUT';
  authorizedOperation:string;writeOwner:string;
  definition:{kind:'REFERENCE'|'DERIVED'|'CONTAINS';cardinality:'ONE'|'ZERO_OR_ONE'|'MANY';
    required:boolean;keySource:string;withdrawal:'RESTRICT'|'KEEP_HISTORY'|'EXPLICIT_REVERSAL'};
}

/** 已授权的跨对象节点，补偿节点通过 parentEvent 指向实际创建投递。 */
export type OperationTrace=OperationPlans['runs'][number]&{
  /** 仅显示原服务允许读取的状态，缺失不代表成功。 */
  receipts?:{service:'WORKFLOW'|'PRINT'|'EVENT';state:string;consumer?:string;attempts?:number}[];
  history:{attemptNo:number;outcome:string;failureCode?:string;startedAt:string;finishedAt:string}[];
  sourceType:string;batchId:string;parentEvent?:string;batchState:string;remaining:number;failed:number;failureCode?:string
};
