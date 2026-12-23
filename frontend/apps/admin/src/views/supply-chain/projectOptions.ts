import type {
  ProjectOption,
  ProjectOptionsApi,
  ProjectOrganizationOption
} from "@appnexus/supply-chain/project";
import { http } from "@/utils/http";
import { masterDataApi } from "@/api/masterData";
import { organizationApi } from "@/api/organization";
import { personnelApi } from "@/api/personnel";
import { productCatalogApi } from "@/api/productCatalog";
import { productV1Api } from "@/api/productV1";

const dictionary = (code: string) =>
  http.request<{ value: string; name: string }[]>("get", "/api/configuration/dictionaries/lookup/" + encodeURIComponent(code));

async function directoryOptions<T extends { id: string; name?: string }>(
  read: (page: number, size: number) => Promise<{ rows: T[]; total: number }>,
  available: (row: T) => boolean = () => true
): Promise<ProjectOption[]> {
  const options: ProjectOption[] = [];
  const pageSize = 100;
  for (let page = 1; ; page++) {
    const { rows, total } = await read(page, pageSize);
    options.push(...rows.filter(available).map(row => ({ value: row.id, label: row.name ?? row.id })));
    if (!rows.length || page * pageSize >= total) return options;
  }
}

/** 业务项目编辑器复用的主数据与字典授权查询适配。 */
export const projectOptions: ProjectOptionsApi = {
  async organizations(): Promise<ProjectOrganizationOption[]> {
    const [types, units] = await Promise.all([organizationApi.types(), organizationApi.treeUnits()]);
    const codes = new Map(types.map(type => [type.id, type.code]));
    return units.map(unit => ({
      value: unit.id,
      label: unit.name,
      typeCode: codes.get(unit.typeId) ?? "",
      enabled: unit.enabled,
      localCurrency: unit.localCurrency ?? null
    }));
  },
  staff: () => directoryOptions((page, size) => personnelApi.list("person", { keyword: "", enabled: true, page, size })),
  partners: () => directoryOptions((page, size) => masterDataApi.list("partner", { keyword: "", enabled: true, page, size })),
  products: () => directoryOptions((page, size) => productV1Api.list({ name: "", code: "", archived: false, page, size })),
  units: () => directoryOptions((page, size) => productCatalogApi.list("unit", { keyword: "", page, size }), row => row.enabled),
  tradeTypes: () => dictionary("supply_trade_type")
};
