import type { StatusHistoryPage } from "../index";

/** 核算组适用部门关联视图。 */
export interface AccountingGroupDepartmentLink {
  departmentId: string;
  departmentCode: string;
  departmentName: string;
  departmentEnabled: boolean;
  isDefault: boolean;
}

/** 核算组树节点与详情记录。 */
export interface AccountingGroupRecord {
  id: string;
  parentId: string | null;
  depth: number;
  code: string;
  name: string;
  organizationId: string;
  organizationName: string | null;
  remarks: string;
  enabled: boolean;
  version: number;
  path: string;
  leaf: boolean;
  hasChildren: boolean;
  parentVisible: boolean;
  departments: AccountingGroupDepartmentLink[];
}

export interface AccountingGroupPage {
  rows: AccountingGroupRecord[];
  total: number;
  page: number;
  size: number;
}

export interface AccountingGroupOrganizationOption {
  id: string;
  code: string;
  name: string;
  parentId: string | null;
  enabled: boolean;
}

export interface AccountingGroupCreateInput {
  parentId: string | null;
  code: string;
  name: string;
  organizationId: string;
  remarks: string;
}

export interface AccountingGroupUpdateInput {
  parentId: string | null;
  name: string;
  organizationId: string;
  remarks: string;
  version: number;
}

export interface AccountingGroupMoveInput {
  parentId: string | null;
  version: number;
}

export interface AccountingGroupStatusInput {
  enabled: boolean;
  version: number;
}

export interface AccountingGroupDepartmentAssignment {
  departmentId: string;
  isDefault: boolean;
}

export interface AccountingGroupAssignDepartmentsInput {
  departments: AccountingGroupDepartmentAssignment[];
  version: number;
}

/** 单据选择器可用核算组候选项。 */
export interface AccountingGroupSelectableOption {
  id: string;
  code: string;
  name: string;
  organizationId: string;
  organizationName: string | null;
  parentId: string | null;
  path: string;
  leaf: boolean;
  version: number;
  departmentLinked: boolean;
  departmentDefault: boolean;
}

export interface AccountingGroupSelectablePage {
  rows: AccountingGroupSelectableOption[];
  total: number;
  page: number;
  size: number;
}

export interface AccountingGroupDefaultResponse {
  found: boolean;
  option: AccountingGroupSelectableOption | null;
}

export interface AccountingGroupApi {
  list(params: {
    parentId?: string;
    rootOnly?: boolean;
    keyword?: string;
    enabled?: boolean;
    page?: number;
    size?: number;
  }): Promise<AccountingGroupPage>;
  read(id: string): Promise<AccountingGroupRecord>;
  organizationOptions(action: "read" | "create" | "update"): Promise<AccountingGroupOrganizationOption[]>;
  create(input: AccountingGroupCreateInput): Promise<AccountingGroupRecord>;
  update(id: string, input: AccountingGroupUpdateInput): Promise<AccountingGroupRecord>;
  move(id: string, input: AccountingGroupMoveInput): Promise<AccountingGroupRecord>;
  setStatus(id: string, input: AccountingGroupStatusInput): Promise<AccountingGroupRecord>;
  readStatusHistory(id: string, page: number, size: number): Promise<StatusHistoryPage>;
  listDepartments(id: string): Promise<AccountingGroupDepartmentLink[]>;
  assignDepartments(id: string, input: AccountingGroupAssignDepartmentsInput): Promise<AccountingGroupRecord>;
  selectable(params: {
    keyword?: string;
    departmentId?: string;
    page?: number;
    size?: number;
  }): Promise<AccountingGroupSelectablePage>;
  defaultForDepartment(departmentId: string): Promise<AccountingGroupDefaultResponse>;
}

/** 固定核算组主数据 API 适配器；所有租户与权限校验由服务端执行。 */
export function createAccountingGroupApi(http: {
  request<T>(method: "get" | "post" | "put" | "delete", url: string, config?: Record<string, unknown>): Promise<T>;
}): AccountingGroupApi {
  const base = "/api/master-data/accounting-groups";
  async function mutate<T>(method: "post" | "put", url: string, data: object): Promise<T> {
    const csrf = await http.request<{ headerName: string; token: string }>("get", "/bff/csrf");
    return http.request<T>(method, url, { data, headers: { [csrf.headerName]: csrf.token } });
  }
  return {
    list: params => http.request("get", base, { params }),
    read: id => http.request("get", `${base}/${encodeURIComponent(id)}`),
    organizationOptions: action => http.request("get", `${base}/organization-options`, { params: { action } }),
    create: input => mutate("post", base, input),
    update: (id, input) => mutate("put", `${base}/${encodeURIComponent(id)}`, input),
    move: (id, input) => mutate("put", `${base}/${encodeURIComponent(id)}/parent`, input),
    setStatus: (id, input) => mutate("put", `${base}/${encodeURIComponent(id)}/status`, input),
    readStatusHistory: (id, page, size) =>
      http.request("get", `${base}/${encodeURIComponent(id)}/status-history`, { params: { page, size } }),
    listDepartments: id => http.request("get", `${base}/${encodeURIComponent(id)}/departments`),
    assignDepartments: (id, input) =>
      mutate("put", `${base}/${encodeURIComponent(id)}/departments`, input),
    selectable: params => http.request("get", `${base}/selectable`, { params }),
    defaultForDepartment: departmentId =>
      http.request("get", `${base}/default-for-department`, { params: { departmentId } })
  };
}
