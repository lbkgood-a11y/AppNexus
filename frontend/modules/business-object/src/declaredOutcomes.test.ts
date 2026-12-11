import { describe, expect, it } from "vitest";
import { declaredOutcomes } from "./declaredOutcomes";
import type { Descriptor } from "./index";

/** 使用最小声明验证回执展示边界，测试不启动真实工作流。 */
function notice(): Descriptor {
  const objectType = "BulkInboundReceipt";
  const operationCode = "issue";
  const code = objectType + "." + operationCode;
  return {
    objectType, nameZh:"入仓通知单", nameEn:"Notice", version:3, category:"TRANSACTION",
    module:"bulk-warehousing", fields:[], operations:[{
      operationCode, operationId:code, nameZh:"提交", nameEn:"Submit", permissionCode:"warehousing.inbound:issue",
      interaction:{code,version:1,objectType,operationCode,trigger:"USER_ACTION",capabilities:[{
        service:"WORKFLOW",completion:"CALLBACK",reference:"inboundNoticeApproval",
        purpose:"approval",outcomeStates:{APPROVED:"ISSUED",REJECTED:"CANCELLED"},fields:[],outcomes:["APPROVED","REJECTED","OTHER"]
      }]}
    }]
  };
}

describe("声明回执投影",()=>{
  it("只展示已确认的批准及驳回终态",()=>{
    expect(declaredOutcomes(notice()).map(row=>row.state)).toEqual(["ISSUED","CANCELLED","—"]);
  });
  it("缺省状态映射时不根据名称或版本猜测终态",()=>{
    const other=notice();
    delete other.operations[0].interaction.capabilities[0].outcomeStates;
    for(const item of [other,{...other,version:4},{...other,objectType:"Other"}]){
      expect(declaredOutcomes(item).every(row=>row.state==="—")).toBe(true);
    }
  });
  it("专用操作没有回执时不生成转换",()=>{
    const item=notice();
    item.operations[0].interaction.capabilities=[];
    expect(declaredOutcomes(item)).toEqual([]);
  });
});
