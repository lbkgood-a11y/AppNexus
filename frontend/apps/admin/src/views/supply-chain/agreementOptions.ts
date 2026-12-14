import { http } from "@/utils/http";
import { masterDataApi } from "@/api/masterData";
import { organizationApi } from "@/api/organization";
import { personnelApi } from "@/api/personnel";
import { productCatalogApi } from "@/api/productCatalog";
import { productV1Api } from "@/api/productV1";

/** 选项只用于页面选择，服务端在保存和提交时重新校验引用资格。 */
export interface Option { value: string; label: string }

/** 组织类型与单元，用于筛选法人组织和业务部门。 */
export interface OrganizationOption extends Option { typeCode: string; enabled: boolean; localCurrency?: string | null }

const dictionary = (code: string) =>
  http.request<{ value: string; name: string }[]>("get", "/api/configuration/dictionaries/lookup/" + encodeURIComponent(code));

/** 沿用目录的授权分页。页码从 1 开始，每页最多 100 条，确保后续页的档案也可选。 */
async function directoryOptions<T extends { id: string; name?: string }>(
  read: (page: number, size: number) => Promise<{ rows: T[]; total: number }>,
  available: (row: T) => boolean = () => true
): Promise<Option[]> {
  const options: Option[] = [];
  const pageSize = 100;
  for (let page = 1; ; page++) {
    const { rows, total } = await read(page, pageSize);
    options.push(...rows.filter(available).map(row => ({ value: row.id, label: row.name ?? row.id })));
    if (!rows.length || page * pageSize >= total) return options;
  }
}

/** 协议编辑复用各目录已授权的读取接口，服务端仍复核实际引用资格。 */
export const agreementOptions = {
  /** 组织类型和单元；法人组织按不可变类型编码识别。 */
  async organizations(): Promise<OrganizationOption[]> {
    const [types, units] = await Promise.all([organizationApi.types(), organizationApi.treeUnits()]);
    const codes = new Map(types.map(type => [type.id, type.code]));
    return units.map(unit => ({
      value: unit.id, label: unit.name, typeCode: codes.get(unit.typeId) ?? "", enabled: unit.enabled,
      localCurrency: unit.localCurrency ?? null
    }));
  },
  /** 人员档案选项，用于选择业务员。 */
  staff(): Promise<Option[]> {
    return directoryOptions((page, size) => personnelApi.list("person", { keyword: "", enabled: true, page, size }));
  },
  /** 客商选项；角色由服务端按引用类型复核，页面不做角色判定。 */
  partners(): Promise<Option[]> {
    return directoryOptions((page, size) => masterDataApi.list("partner", { keyword: "", enabled: true, page, size }));
  },
  /** 商品选项。 */
  products(): Promise<Option[]> {
    return directoryOptions((page, size) => productV1Api.list({ name: "", code: "", archived: false, page, size }));
  },
  /** 商品计量单位选项。 */
  units(): Promise<Option[]> {
    return directoryOptions((page, size) => productCatalogApi.list("unit", { keyword: "", page, size }),
      row => row.enabled);
  },
  /** 租户已配置的报告币；未配置时对应项为空。 */
  async reportCurrencies(): Promise<{ report1?: string; report2?: string }> {
    const rows = await http.request<{ key: string; value: string }[]>("get", "/api/configuration/parameters");
    const value = (key: string) => rows.find(row => row.key === key)?.value || undefined;
    return { report1: value("accounting.report-currency-1"), report2: value("accounting.report-currency-2") };
  },
  agreementNatures: () => dictionary("supply_agreement_nature"),
  tradeTypes: () => dictionary("supply_trade_type"),
  signingTypes: () => dictionary("supply_signing_type"),
  settlementTimings: () => dictionary("supply_settlement_timing"),
  paymentMethods: () => dictionary("supply_payment_method"),
  dueDateBases: () => dictionary("supply_due_date_basis"),
  commissionBases: () => dictionary("supply_commission_basis")
};

/** ISO 4217 币种候选，沿用租户参数页的币种选择方式。 */
export const currencies = Intl.supportedValuesOf("currency");
