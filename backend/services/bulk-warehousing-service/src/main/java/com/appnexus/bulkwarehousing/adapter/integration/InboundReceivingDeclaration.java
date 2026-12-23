package com.appnexus.bulkwarehousing.adapter.integration;

import com.appnexus.bulkwarehousing.api.InboundOperations;
import com.appnexus.bulkwarehousing.api.WarehouseBalances;
import com.appnexus.platform.tenant.TenantAccess;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.LinkedHashMap;
import com.appnexus.bulkwarehousing.api.inboundexecution.ReadInboundWorkbenchDetailUseCase;
import com.appnexus.bulkwarehousing.api.inboundexecution.CreateInboundTaskUseCase.*;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.DedicatedOperations;
import com.appnexus.contracts.businessobject.ObjectApprovalSummaryProvider;
import com.appnexus.contracts.businessobject.ObjectRecordLinkProvider;
import java.util.Map;
import java.util.List;
import java.util.Set;

/** 入仓通知签发的唯一对象声明。专用进程内命令使用同一权限编码，提交复用通用审批，终态由仓储统一签发。 */
public final class InboundReceivingDeclaration implements com.appnexus.contracts.businessobject.ObjectFieldRoutes.Provider,
    ObjectApprovalSummaryProvider, ObjectRecordLinkProvider {
    private static final com.appnexus.contracts.businessobject.ObjectFieldRoutes FIELDS=
            com.appnexus.contracts.businessobject.ObjectFieldRoutes.load(InboundReceivingDeclaration.class,"BulkInboundReceipt");
    /** @return 此对象内置的字段来源和真实入口逐操作约束 */
    @Override public com.appnexus.contracts.businessobject.ObjectFieldRoutes fieldRoutes(){return FIELDS;}

  private final java.util.function.Supplier<com.appnexus.bulkwarehousing.application.InboundReceivingService> runtime;
  private final String object;
  private final String nameZh;
  private final String nameEn;

  private final Supplier<ReadInboundWorkbenchDetailUseCase> details;
  private final Supplier<WarehouseBalances> balances;
  private final Supplier<TenantAccess> tenants;
  private final Supplier<com.appnexus.bulkwarehousing.api.inboundexecution.CreateInboundTaskUseCase> arrivals;

  /**
   * @param object 本模块唯一对象编码
   * @param nameZh 中文名
   * @param nameEn 英文名
   * @param runtime 受控审批运行端口，延迟装配避免循环
   * @param balances 原单授权读取用例
   * @param details 工作台独立授权卡片，只供专业回执摘要关联
   * @param arrivals 到场登记独立授权用例，延迟装配
   * @param tenants 当前有效成员目录
   */
  public InboundReceivingDeclaration(String object, String nameZh, String nameEn,
      java.util.function.Supplier<com.appnexus.bulkwarehousing.application.InboundReceivingService> runtime,
      Supplier<WarehouseBalances> balances, Supplier<TenantAccess> tenants, Supplier<com.appnexus.bulkwarehousing.api.inboundexecution.CreateInboundTaskUseCase> arrivals,
      Supplier<ReadInboundWorkbenchDetailUseCase> details) {
    this.details=details;
    this.arrivals=arrivals;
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
        "inboundNoticeApproval","approval",List.of(noticeNumber),Set.of("APPROVED","REJECTED"),"inbound.notice.approval",1,true,
        Map.of("APPROVED","ISSUED","REJECTED","CANCELLED"));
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

  /** 由真实成员目录重建主体，禁止使用客户端提供的组织或成员键。 */
  private VerifiedTenantContext arrivalSubject(Context c){
    var actor=UUID.fromString(c.actorId());
    var tenant=UUID.fromString(c.tenantId());
    var member=tenants.get().available(actor).stream().filter(m->tenant.equals(m.tenantId())).findFirst()
        .orElseThrow(()->new Rejection(403,"BUSINESS_OBJECT_ACCESS_DENIED"));
    return new VerifiedTenantContext(actor,tenant,member.memberId(),1,optionalId(c.personId()),optionalId(c.organizationId()));
  }

  /** 只开放原作业登记命令，来源通知主键直接传入目标，不接受客户端更换关联主键。 */
  @Override public List<ObjectRelation> relations(){
    return List.of(new ObjectRelation("BulkInboundTask",RelationKind.DERIVED,Cardinality.MANY,false,
        "noticeId","create_from_notice",Withdrawal.KEEP_HISTORY));
  }
  /** {@inheritDoc} */
  @Override public RecordLink recordLink(){
    return new PreparationLink(){
      /** {@inheritDoc} */
      public String eventCode(){return "arrival";}
      /** {@inheritDoc} */
      public PreparationInput preparationInput(){return new PreparationInput("reference","TEXT","taskNo");}
      /** {@inheritDoc} */
      public boolean accepts(LinkInput input,boolean automatic){
        return input.identity()!=null&&(!automatic||input.templateId()!=null);
      }
      /** {@inheritDoc} */
      public List<String> mappingKeys(){return List.of("templateId","identity");}
      /** {@inheritDoc} */
      public String lookupOperation(){return "BulkWarehouseStockBalance.list_inbound_notices";}
      /** {@inheritDoc} */
      public Map<String,String> prerequisiteOutcomes(){return Map.of(object+".issue","APPROVED");}
      /** {@inheritDoc} */
      public LinkInput mapInput(LinkInput input,Map<String,String> mapped,Map<String,Object> options){
        var identity=mapped.getOrDefault("identity",input.identity());
        var template=input.templateId();
        if(mapped.containsKey("templateId")){
          var value=mapped.get("templateId");
          if(!value.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))
            throw new Rejection(400,"BUSINESS_OBJECT_INPUT_INVALID");
          template=UUID.fromString(value);
        }
        if(identity==null||!(options.get("identities") instanceof java.util.Collection<?> ids)
            ||ids.stream().noneMatch(v->identity.equals(String.valueOf(v))))
          throw new Rejection(400,"BUSINESS_OBJECT_INPUT_INVALID");
        return new LinkInput(input.requestId(),template,identity,input.identifier());
      }
      /** {@inheritDoc} */
      @Override public void authorizeSupplementalRecord(Context c,UUID record,boolean write){
        var subject=arrivalSubject(c);
        if(write) runtime.get().authorizeSupplementalUpdate(subject,record);
        else balances.get().document(subject,WarehouseBalances.DocumentKind.INBOUND_NOTICE,record.toString());
      }
      public String target(){return "BulkInboundTask.create_from_notice";}
      public Map<String,Object> options(Context c,UUID record){
        var options=arrivals.get().context(arrivalSubject(c),record);
        return Map.of("templates",options.template()==null?options.templates():List.of(options.template()),
            "identities",options.identities(),"creatable",options.creatable());
      }
      /** 调度详情必须同时获准读取来源库存、车次与现场详情。 */
      @Override public Set<String> evidencePermissions(){
        return Set.of(WarehouseBalances.READ_PERMISSION,
            com.appnexus.bulkwarehousing.api.inboundexecution.CreateInboundTaskUseCase.PERMISSION,ReadInboundWorkbenchDetailUseCase.DETAIL);
      }
      /** 原申请人才可见审批结果；回执引用必须来自当前租户真实车次及授权卡片。 */
      @Override public Evidence evidence(Context c,UUID task,Set<String> visible){
        if(!visible.contains("BulkInboundTask"))return null;
        var subject=arrivalSubject(c);
        var source=arrivals.get().sourceNotice(subject,task);
        if(source==null)return null;
        var approved=runtime().approvalRecord(c,source.toString(),false);
        String state=approved!=null&&c.actorId().equals(approved.applicantId())?approved.state():null;
        var detail=details.get().detail(subject,task);
        Object receipt=visible.contains("BulkWarehouseReceiptOrder")?detail.receipt().get("id"):null;
        return new Evidence(state,task.toString(),com.appnexus.contracts.data.TransactionalBusinessEvents.Type.INBOUND_RECEIPT_POSTED,
            receipt==null?null:UUID.fromString(receipt.toString()));
      }
      public Map<String,String> preparationTargets(){
        return Map.of("BulkInboundQualityOrder","prepare","BulkInboundMeteringOrder","prepare",
            "BulkWarehouseReceiptOrder","prepare");
      }
      public Map<String,String> preparationFields(){
        return Map.of("taskNo","TEXT","templateCode","TEXT","qualityStrategy","TEXT");
      }
      public Map<String,String> preparationFacts(Context c,UUID task){
        return arrivals.get().facts(arrivalSubject(c),task);
      }
      public void prepare(Context c,UUID task,UUID job,String target,String reference){
        String kind=switch(target){
          case "BulkInboundQualityOrder" -> "QUALITY";
          case "BulkInboundMeteringOrder" -> "METER";
          case "BulkWarehouseReceiptOrder" -> "RECEIPT";
          default -> throw new Rejection(400,"BUSINESS_OBJECT_INPUT_INVALID");
        };
        arrivals.get().prepare(arrivalSubject(c),task,job,kind,reference);
      }
      public UUID execute(Context c,UUID record,LinkInput input,java.util.function.Consumer<UUID> onCreated){
        var subject=arrivalSubject(c);
        var tasks=arrivals.get();
        tasks.context(subject,record);
        // 原用例已复核租户和来源行权限，锁定批准回执后才能登记，拒绝历史无审批单据。
        var approved=runtime().approvalRecord(c,record.toString(),true);
        if(!"APPROVED".equals(approved.state())||approved.deliveryId()==null)
          throw new Rejection(409,"INBOUND_STATE_CONFLICT");
        return tasks.create(subject,record,new InboundArrivalCommand(input.requestId(),input.templateId(),
            VehicleIdentity.valueOf(input.identity()),input.identifier()),onCreated).id();
      }
    };
  }
}
