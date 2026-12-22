/** 工作流公开模型；所有业务调用经注入API，领域组件不依赖应用壳内部实现。 */
export type Kind =
  | "START"
  | "END"
  | "REVIEW"
  | "HANDLE"
  | "ACTION"
  | "WAIT"
  | "CHOICE"
  | "MERGE"
  | "FORK"
  | "JOIN";
/** 节点配置；timeoutSeconds为秒，60—2592000，超时不会自动通过；retries为0—5次。 */
export interface WorkflowNode {
  /** 画布坐标，像素；0—20000，只影响展示，缺省由拓扑布局计算。 */
  position?: { x: number; y: number } | null;
  id: string;
  name: string;
  kind: Kind;
  people: { kind: string; reference: string }[];
  completion: "ALL" | "ANY" | "SEQUENTIAL";
  allowSelf: boolean;
  capability: string | null;
  required: string[];
  input: Record<string, string>;
  retries: number;
  timeoutSeconds: number;
  join: string | null;
  separate: boolean;
}
/** 受控连接，只有CHOICE允许条件和默认分支。 */
export interface Edge {
  /** 固定比较符；缺省 EQ 兼容旧定义，大小比较仅允许 NUMBER 字段和十进制常量。 */
  operator?: "EQ" | "NE" | "NUM_EQ" | "NUM_NE" | "GT" | "GE" | "LT" | "LE" | null;
  from: string;
  to: string;
  field: string | null;
  value: string | null;
  defaultEdge: boolean;
}
/** 审批型与端到端型共享图模型；实例绑定发布快照。 */
export interface WorkflowModel {
  /** 随发布版本冻结的工作台显示模板，空值沿用原展示。 */
  approvalSummary?: { title?: string; description?: string; markdown?: boolean } | null;
  name: string;
  objectType: string;
  purpose: string;
  mode: "APPROVAL" | "BUSINESS";
  entryCapability: string;
  matches: { field: string; value: string }[];
  nodes: WorkflowNode[];
  edges: Edge[];
  terminalActions: Record<string, string>;
  copies?: { kind: string; reference: string }[];
  withdrawalCapability?: string | null;
}
/** 已注册业务能力，只展示契约元数据，不携带凭据或任意URL。 */
export interface Capability {
  key: string;
  name: string;
  permission: string;
  route: string;
  inputs: string[];
  outputs: string[];
}
/** 列表数据，JSON只在定义编辑器解析，不作为任意脚本执行。 */
export interface Definition {
  id: string;
  revision: number;
  model: string;
  enabled: boolean;
  published: number;
}
/** 服务端返回的受限事实记录；字段来自明确工作流API。 */
export type Row = Record<string, any>;
/** 写请求幂等标识由应用适配器生成；客户端不得传入租户或操作者。 */
/** 工作台分页参数；首次加载可附浏览器时区以获取全量概览。 */
export interface WorkbenchQuery {
  page: number;
  pageSize: number;
  keyword: string;
  objectType: string;
  overdue: boolean;
  zone?: string;
}

/** 服务端按已授权记录统计，日历仅返回每天最早四条。 */
export interface WorkbenchOverview {
  todo: number;
  done: number;
  started: number;
  overdue: number;
  outcomes: { outcome: string; count: number }[];
  nearest: Row[];
  days: { date: string; count: number; items: Row[] }[];
}

/** 当前页与同范围筛选总数，类型选项来自完整授权视图。 */
export interface WorkbenchPage {
  items: Row[];
  total: number;
  objectTypes: string[];
  overview?: WorkbenchOverview | null;
}

/** 仍锁定在旧流程版本的业务配置绑定摘要，用于流程发布后引导前往业务配置升级。 */
export interface OutdatedWorkflowBinding {
  objectType: string;
  bindingId: string;
  bindingName: string;
  operationCode: string;
  boundVersion: number;
  latestVersion: number;
  /** 为 true 表示已发布业务配置仍绑定旧版本；为 false 表示草稿绑定停留在旧版本。 */
  published: boolean;
}

export interface WorkflowApi {
  configuration: () => Promise<BusinessConfiguration>;
  capabilities: () => Promise<string[]>;
  businesses: () => Promise<Capability[]>;
  definitions: () => Promise<Definition[]>;
  save: (
    id: string,
    revision: number,
    model: WorkflowModel,
  ) => Promise<{ revision: number }>;
  validate: (model: WorkflowModel) => Promise<string[]>;
  preview: (
    model: WorkflowModel,
    sample: Record<string, string>,
  ) => Promise<string[]>;
  withdraw: (id: string, reason: string) => Promise<unknown>;
  publish: (
    id: string,
    revision: number,
  ) => Promise<{ version: number; revision: number }>;
  disable: (id: string, revision: number, reason: string) => Promise<unknown>;
  versions: (id: string) => Promise<Row[]>;
  workbench: (view: string, query: WorkbenchQuery) => Promise<WorkbenchPage>;
  task: (id: string) => Promise<Row>;
  detail: (id: string) => Promise<Row>;
  complete: (
    id: string,
    action: string,
    values: Record<string, string>,
    comment?: string,
  ) => Promise<unknown>;
  reassign: (id: string, actor: string, reason: string) => Promise<unknown>;
  retry: (id: string, reason: string) => Promise<unknown>;
  /** 可选：查询目标业务对象中仍绑定该流程旧版本的配置，无业务配置读权限时返回空数组。 */
  outdatedBindings?: (
    objectType: string,
    definitionId: string,
    latestVersion: number,
  ) => Promise<OutdatedWorkflowBinding[]>;
}
/** 初始草稿只有开始与结束，未配置业务能力不可发布，禁止伪造可用默认流程。 */
export function emptyModel(): WorkflowModel {
  return {
    name: "",
    objectType: "",
    purpose: "",
    mode: "APPROVAL",
    entryCapability: "",
    matches: [],
    nodes: [newNode("start", "START"), newNode("end", "END")],
    edges: [
      {
        from: "start",
        to: "end",
        field: null,
        value: null,
        defaultEdge: false,
      },
    ],
    terminalActions: {},
    copies: [],
    withdrawalCapability: null,
  };
}
/** 创建节点使用统一安全默认值：不自审，重试2次，期限86400秒。名称需由使用者填写。 */
export function newNode(id: string, kind: Kind): WorkflowNode {
  return {
    id,
    name: id,
    kind,
    people: [],
    completion: "ALL",
    allowSelf: false,
    capability: null,
    required: [],
    input: {},
    retries: 2,
    timeoutSeconds: 86400,
    join: null,
    separate: true,
  };
}

/** 后端注册的业务配置目录；不允许浏览器声明任意单据、函数或接口 URL。 */
export interface BusinessProfile {
  objectType: string;
  purpose: string;
  nameZh: string;
  nameEn: string;
  descriptionZh: string;
  descriptionEn: string;
  fields: {
    key: string;
    nameZh: string;
    nameEn: string;
    type: "NUMBER" | "BOOLEAN" | "TEXT";
    unitZh: string;
    unitEn: string;
  }[];
  outcomes: {
    result: string;
    capability: string;
    nameZh: string;
    nameEn: string;
  }[];
  withdrawalCapability: string | null;
  /** 仅可选择租户账号审批，无需维护人员、组织或岗位。 */
  accountOnlyApproval?: boolean;
}
/** 当前租户真实目录，只有名称及稳定 ID，不包含凭据、联系方式或任意对象原文。 */
export { collectOutdatedWorkflowBindings } from "./approvalSummaryTemplate";

export interface BusinessConfiguration {
  documents: { capability: string; profile: BusinessProfile; summaryFields?: string[]; dataContract?: {code:string;version:number;purpose:string;fields:{path:string;type:string;required:boolean;unit:string}[]} }[];
  options: Record<
    "members" | "organizations" | "positions",
    { id: string; name: string }[]
  >;
}
