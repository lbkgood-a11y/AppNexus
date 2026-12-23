<script setup lang="ts">
import InboundTemplateManagement, {
  type InboundTemplateApi,
  type InboundTemplateRecord
} from "@appnexus/warehousing/inbound-templates";
import { executeObjectCommand } from "@/api/objectExecution";
import { warehouseTitleApi } from "@/api/warehouseTitle";
import { http, requestErrorMessage } from "@/utils/http";

/** 入库品类模板宿主薄壳：注入统一 HTTP/对象命令与商品查询，业务逻辑位于 @appnexus/warehousing。 */
const path = "/api/bulk-commodity-templates";
const api: InboundTemplateApi = {
  list: (page, pageSize) => http.request<{ rows: InboundTemplateRecord[]; total: number }>("get", path, { params: { page, pageSize } }),
  create: draft => executeObjectCommand(path, draft),
  update: (id, rowVersion, draft) => http.mutate("put", `${path}/${encodeURIComponent(id)}`, { data: { rowVersion, draft } }),
  publish: (id, rowVersion) => executeObjectCommand(`${path}/${encodeURIComponent(id)}:publish`, { rowVersion }),
  products: keyword => warehouseTitleApi.products(keyword)
};
</script>

<template>
  <InboundTemplateManagement :api="api" :error-text="requestErrorMessage" />
</template>
