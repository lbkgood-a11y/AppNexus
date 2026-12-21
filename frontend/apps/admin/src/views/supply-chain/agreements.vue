<script setup lang="ts">
import AgreementWorkspace from "@appnexus/supply-chain/agreements";
import { accountingGroupApi } from "@/api/masterData";
import { issueObjectCode, listCodingOptions } from "@/api/objectExecution";
import { supplyAgreements } from "@/api/supplyAgreements";
import { workflowApi } from "@/api/workflow";
import { requestErrorMessage } from "@/utils/http";
import { currentTenant } from "@/utils/tenantContext";
import { agreementOptions } from "./agreementOptions";

defineOptions({ inheritAttrs: false });

/** 复用平台对象编码接口，供协议新建表单查询规则和发号。 */
const codingApi = {
  listOptions: () => listCodingOptions("SupplyAgreement", "agreementNo"),
  issue: (key: string, requestId: string) => issueObjectCode("SupplyAgreement", key, requestId)
};
</script>

<template>
  <AgreementWorkspace
    v-bind="$attrs"
    :api="supplyAgreements"
    :options-api="agreementOptions"
    :coding-api="codingApi"
    :accounting-group-api="accountingGroupApi"
    :withdraw="workflowApi.withdraw"
    :tenant-id="currentTenant?.tenantId"
    :error-text="requestErrorMessage"
  />
</template>
