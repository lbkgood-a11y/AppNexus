package com.appnexus.bulkwarehousing.adapter.integration;

import com.appnexus.bulkwarehousing.api.InboundOperations;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.DedicatedOperations;
import java.util.Map;
import java.util.List;
import java.util.Set;

/** 入仓通知签发的唯一对象声明。专用进程内命令使用同一权限编码，提交复用通用审批，终态由仓储统一签发。 */
public final class InboundReceivingDeclaration implements Provider {
  private final java.util.function.Supplier<com.appnexus.contracts.businessobject.BusinessObjectRuntime> runtime;
  private final String object;
  private final String nameZh;
  private final String nameEn;

  /** @param object 本模块的唯一对象编码 @param nameZh 中文名 @param nameEn 英文名 */
  public InboundReceivingDeclaration(String object, String nameZh, String nameEn,
      java.util.function.Supplier<com.appnexus.contracts.businessobject.BusinessObjectRuntime> runtime) {
    this.runtime=runtime;
    this.object = object;
    this.nameZh = nameZh;
    this.nameEn = nameEn;
  }

  /** {@inheritDoc} */
  @Override public com.appnexus.contracts.businessobject.BusinessObjectRuntime runtime(){return runtime.get();}

  /** {@inheritDoc} */
  @Override public String approvalDocumentOperation(){
    return com.appnexus.bulkwarehousing.api.WarehouseBalances.OBJECT+".read_document";
  }

  /** {@inheritDoc} */
  @Override public Descriptor descriptor() {
    var issue=InboundOperations.ISSUE;
    var noticeNumber=new Field("noticeNo","入仓通知单号","Inbound notice number","TEXT","",true);
    var workflow=new com.appnexus.contracts.businessobject.InteractionContract.Capability(
        com.appnexus.contracts.businessobject.InteractionContract.Service.WORKFLOW,
        com.appnexus.contracts.businessobject.InteractionContract.Completion.CALLBACK,
        "inboundNoticeApproval","approval",List.of(noticeNumber),Set.of("APPROVED","REJECTED"),"inbound.notice.approval",1,true);
    var operation=new Operation("issue",issue.nameZh(),issue.nameEn(),issue.permission(),"BulkInboundReceipt.issue",
        new PageOperation("warehousing/inbound-notices","/warehousing/inbound-notices",
            issue.nameZh(),issue.nameEn(),"POST","/api/bulk-inbound-receipts:issue"),List.of(),
        new com.appnexus.contracts.businessobject.InteractionContract(object+"."+issue.code(),1,object,issue.code(),
            issue.nameZh(),issue.nameEn(),com.appnexus.contracts.businessobject.InteractionContract.Trigger.USER_ACTION,List.of(workflow)));
    var update=DedicatedOperations.operation("BulkInboundReceipt","update","编辑入仓通知","Edit inbound notice",
        InboundOperations.UPDATE.permission(),new PageOperation("warehousing/inbound-notices","/warehousing/inbound-notices",
        "编辑入仓通知","Edit inbound notice","PUT","/api/bulk-inbound-notices/{id}"));
    var fields=List.of(
        new Field("noticeNo","入仓通知单号","Inbound notice number","TEXT","",false),
        new Field("appointmentNo","业务单号","Upstream document number","TEXT","",false),
        new Field("plannedConveyance","计划车牌或船号","Planned vehicle or vessel number","TEXT","",false),
        new Field("driver.driverName","司机姓名","Driver name","TEXT","",false),
        new Field("driver.driverPhone","联系电话","Driver phone","TEXT","",false),
        new Field("driver.driverIdNumber","证件号","Driver identification number","TEXT","",false),
        new Field("lines.contractNo","明细合同号","Line contract number","TEXT","",false));
    return new Descriptor("BulkInboundReceipt",nameZh,nameEn,"bulk-warehousing",3,
        Category.TRANSACTION,fields,List.of(operation,update),new DataAccess("TENANT",List.of(
            new DataResource(issue.resource(),"",nameZh,nameEn,List.of(
              new DataField("noticeNo","入仓通知单号","Inbound notice number","TEXT",Set.of("READ_ONLY")),
              new DataField("driverName","司机姓名","Driver name","PERSON_NAME",Set.of("READ_ONLY","MASKED","HIDDEN")),
              new DataField("driverPhone","联系电话","Driver phone","PHONE",Set.of("READ_ONLY","MASKED","HIDDEN")),
              new DataField("driverIdNumber","证件号","Driver identification number","IDENTIFIER",Set.of("READ_ONLY","MASKED","HIDDEN"))))),Map.of(issue.code(),Set.of("ALL"),"update",Set.of("ALL"))),
        List.of(new CodingField("noticeNo",issue.code(),64)));
  }
}
