package com.appnexus.bulkwarehousing.adapter.integration;

import com.appnexus.bulkwarehousing.api.InboundOperations;
import com.appnexus.bulkwarehousing.api.WarehouseBalances;
import com.appnexus.platform.tenant.TenantAccess;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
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

  private final Supplier<WarehouseBalances> balances;
  private final Supplier<TenantAccess> tenants;

  /**
   * @param object 本模块唯一对象编码
   * @param nameZh 中文名
   * @param nameEn 英文名
   * @param runtime 受控审批运行端口，延迟装配避免循环
   * @param balances 原单授权读取用例
   * @param tenants 当前有效成员目录
   */
  public InboundReceivingDeclaration(String object, String nameZh, String nameEn,
      java.util.function.Supplier<com.appnexus.contracts.businessobject.BusinessObjectRuntime> runtime,
      Supplier<WarehouseBalances> balances, Supplier<TenantAccess> tenants) {
    this.balances = balances;
    this.tenants = tenants;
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
  @Override public Set<String> approvalSummaryFields() {
    return Set.of("noticeNo", "expectedArrivalAt", "plannedQuantities", "contractNos", "remark", "lineDetails");
  }

  /** {@inheritDoc} */
  @Override public Set<String> approvalSummaryMarkdownFields() {
    return Set.of("lineDetails");
  }

  /** {@inheritDoc} */
  @Override public Map<String,String> readApprovalSummary(Context context,String recordId,long version,Set<String> fields) {
    if (!approvalSummaryFields().containsAll(fields)) throw new Rejection(403,"BUSINESS_OBJECT_FIELD_UNDECLARED");
    var actor = UUID.fromString(context.actorId());
    var tenant = UUID.fromString(context.tenantId());
    var member = tenants.get().available(actor).stream().filter(m -> tenant.equals(m.tenantId())).findFirst()
        .orElseThrow(() -> new Rejection(403,"BUSINESS_OBJECT_ACCESS_DENIED"));
    // 进程内读取复用已验证成员与原单用例；人员、组织仅沿用会话复核后的身份。
    var trusted = new VerifiedTenantContext(actor,tenant,member.memberId(),1,
        optionalId(context.personId()),optionalId(context.organizationId()));
    var document = balances.get().document(trusted,WarehouseBalances.DocumentKind.INBOUND_NOTICE,recordId);
    var header = document.header();
    if (!recordId.equalsIgnoreCase(header.noticeId()) || header.version() != version) return Map.of();

    var values = new LinkedHashMap<String,String>();
    for (var field : fields) {
      String value = switch (field) {
        case "noticeNo" -> header.documentNo();
        case "expectedArrivalAt" -> header.expectedArrivalAt() == null ? null : header.expectedArrivalAt().toString();
        // 多明细按原顺序逐项显示，禁止把不同基础单位的数量直接相加。
        case "plannedQuantities" -> document.lines().stream().map(WarehouseBalances.NoticeLineView::plannedQuantity)
            .filter(java.util.Objects::nonNull).map(quantity -> quantity.stripTrailingZeros().toPlainString())
            .collect(Collectors.joining(" / "));
        case "contractNos" -> document.lines().stream().map(WarehouseBalances.NoticeLineView::contractNo)
            .filter(java.util.Objects::nonNull).filter(valueText -> !valueText.isBlank()).distinct().collect(Collectors.joining(" / "));
        case "remark" -> header.remark();
        case "lineDetails" -> summaryLines(document.lines());
        default -> throw new IllegalStateException("BUSINESS_OBJECT_FIELD_UNDECLARED");
      };
      if (value != null) values.put(field, value);
    }
    return Map.copyOf(values);
  }

  /** 按原明细顺序展示关键字段，可见范围沿用已授权的仓储详情。 */
  private static String summaryLines(List<WarehouseBalances.NoticeLineView> lines) {
    var table = new StringBuilder("| # | 计划量 / Quantity | 合同号 / Contract | 备注 / Notes |\n| --- | ---: | --- | --- |");
    int index = 0;
    for (var line : lines) {
      table.append("\n| ").append(++index).append(" | ")
          .append(markdownCell(line.plannedQuantity() == null ? null : line.plannedQuantity().stripTrailingZeros().toPlainString()))
          .append(" | ").append(markdownCell(line.contractNo()))
          .append(" | ").append(markdownCell(line.remark())).append(" |");
    }
    return table.toString();
  }

  /** 只保留单行文本；编码标点防止明细值改变 Markdown 表结构。 */
  private static String markdownCell(String value) {
    if (value == null) return "";
    var escaped = new StringBuilder();
    value.codePoints().forEach(code -> {
      if (Character.isISOControl(code)) escaped.append(' ');
      else if (code < 128 && !Character.isLetterOrDigit(code) && code != ' ')
        escaped.append("&#").append(code).append(';');
      else escaped.appendCodePoint(code);
    });
    return escaped.toString();
  }

  private static UUID optionalId(String value) {
    return value == null ? null : UUID.fromString(value);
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
