package com.appnexus.bulkwarehousing.application;

import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import com.appnexus.contracts.businessobject.BusinessObjectExecution;
import com.appnexus.contracts.businessobject.BusinessObjectRuntime;
import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.bulkwarehousing.domain.receiving.ReceivingLimit;
import com.appnexus.bulkwarehousing.api.InboundOperations;
import com.appnexus.bulkwarehousing.api.InboundReceiving;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessAuthorization;
import com.appnexus.platform.authorization.AccessPlanning;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.math.BigDecimal;
import java.util.UUID;

/** 核验入仓通知的仓库、货主与品规，并在同一受控事务内写入主单和明细。 */
public final class InboundReceivingService implements InboundReceiving, BusinessObjectRuntime, com.appnexus.contracts.businessobject.BusinessObjects.DataAccessExecutor {
  // 延续既有通知签发的版本 2，已保存的历史版本仍可读取。
  private static final int SIGNED_NOTICE_FLOW_VERSION = 2;

  /** 工作流内部冻结记录读取与终态回执共用的租户、单据键许可。 */
  public static final String APPROVAL_AUTHORITY = "system.warehousing.inbound.approval";
  private final Supplier<BusinessObjectExecution> execution;
  private final InboundReceivingStore store;
  private final InboundReferenceSource source;
  private final AccessPlanning access;
  private final ScopedWriteGate writes;
  private final com.appnexus.platform.authorization.FieldProtection fields;

  /**
   * @param store 入仓写入及事务端口
   * @param source 已授权的单项主数据读取
   * @param access 现有平台权限计划
   * @param writes 在单据写事务中绑定目标记录的公共许可
   */
  public InboundReceivingService(InboundReceivingStore store, InboundReferenceSource source,
      AccessPlanning access, ScopedWriteGate writes,com.appnexus.platform.authorization.FieldProtection fields,
      Supplier<BusinessObjectExecution> execution) {
    this.execution = execution;
    this.store = store;
    this.source = source;
    this.access = access;
    this.writes = writes;
    this.fields = fields;
  }

  /** {@inheritDoc} */
  @Override public java.util.Set<String> enforcedResources() {
    return Set.of(InboundOperations.ISSUE.resource());
  }

  /** {@inheritDoc} */
  @Override
  public void submit(VerifiedTenantContext context, Notice notice) {
    var plan=require(context, InboundOperations.ISSUE);
    var command=normalize(notice);
    checkDriverFields(context,command.driver(),null);
    authorized(plan,() -> {
      source.requireWarehouse(context, command.warehouseId());
      source.owner(context, command.ownerPartnerId());
      validateReferences(context,command);
      writes.authorize(plan,UUID.fromString(notice.id()));
      store.insertSubmitted(context,command,SIGNED_NOTICE_FLOW_VERSION);
      var tenant=context.tenantId().toString();
      var actor=context.accountId().toString();
      var operation=InboundOperations.ISSUE;
      var result=execution.get().execute(new Context(tenant,actor,command.id()),
          new BusinessObjectExecution.Request(operation.object(),command.id(),operation.code(),
              operation.object()+"."+operation.code(),0));
      String instance=(String)result.output().get("instanceId");
      if(instance==null)throw new Rejection(409,"INBOUND_APPROVAL_REQUIRED");
      writes.authorizeServiceOperation(context.tenantId(),APPROVAL_AUTHORITY,List.of(command.id(),actor),()->true);
      store.bindApproval(tenant,command.id(),actor,instance);
      return null;
    });
  }

  /** {@inheritDoc} */
  @Override public void update(VerifiedTenantContext context,Update input) {
    var plan=require(context,InboundOperations.UPDATE);
    if(input==null || input.version()<0)throw invalid();
    var command=normalize(input.notice());
    authorized(plan,()->{
      var original=lockEditableNotice(context,plan,UUID.fromString(command.id()));
      if(original.version()!=input.version())throw new Rejection(409,"INBOUND_VERSION_CONFLICT");
      requireEditableStatus(original);
      source.requireWarehouse(context,command.warehouseId());
      source.owner(context,command.ownerPartnerId());
      validateReferences(context,command);
      var driver=checkDriverFields(context,command.driver(),original.driver());
      store.update(context,withDriver(command,driver),input.version());
      return null;
    });
  }

  /**
   * 补充属性的外层事务内复核通知编辑权限及状态，锁定原单直至属性写入结束。
   * @param context 可信入仓通知编辑主体
   * @param record 原单 UUID
   */
  public void authorizeSupplementalUpdate(VerifiedTenantContext context, UUID record) {
    var plan=require(context,InboundOperations.UPDATE);
    authorized(plan,()->{requireEditableStatus(lockEditableNotice(context,plan,record));return null;});
  }

  /** 原单编辑与补充字段写入共用来源记录、主数据引用及状态校验。 */
  private InboundReceivingStore.Existing lockEditableNotice(VerifiedTenantContext context,AccessPlan plan,UUID record) {
    writes.authorize(plan,record);
    var original=store.lock(context,record.toString());
    if(original==null)throw denied();
    source.requireWarehouse(context,original.warehouseId());
    source.owner(context,original.ownerId());
    for(var productId:original.productIds())source.requireProduct(context,productId);
    return original;
  }

  private static void requireEditableStatus(InboundReceivingStore.Existing original) {
    if(original.approvalState()!=null||!Set.of("DRAFT","ISSUED","RECEIVING").contains(original.status()))
      throw new Rejection(409,"INBOUND_STATE_CONFLICT");
  }

  /** 公共执行只接受本租户申请人刚冻结且尚未绑定实例的版本。 */
  @Override public Snapshot read(Context context,String type,String id,String operation,long version,Set<String> requested) {
    if(!InboundOperations.OBJECT.equals(type)||!InboundOperations.ISSUE.code().equals(operation))throw denied();
    var record=approvalRecord(context,id,true);
    if(!context.actorId().equals(record.applicantId()))throw denied();
    if(version!=record.version()||record.instanceId()!=null||!"SUBMITTED".equals(record.state()))
      throw new Rejection(409,"INBOUND_STATE_CONFLICT");
    return new Snapshot(record.version(),null,record.values(),id);
  }

  /** 无直接可执行的签发命令；终态仅由公共审批桥接交付。 */
  @Override public Result execute(Context context,String type,String id,String operation,long version,Map<String,?> values) {
    throw denied();
  }

  /** 公共审批桥接校验租户用户、任务资格和申请人后使用受控字段。 */
  @Override public ApprovalRecord approvalRecord(Context context,String id,boolean lock) {
    uuid(id);
    writes.authorizeServiceRead(UUID.fromString(context.tenantId()),APPROVAL_AUTHORITY,List.of(id),()->true);
    return store.approval(context.tenantId(),id,lock);
  }

  /** 公共桥接已核验可信终态；存储层复核实例、申请人和版本并原子签发。 */
  @Override public void completeApproval(Context context,String id,long version,String invocation,String instance,String result) {
    if(!Set.of("APPROVED","REJECTED").contains(result))throw denied();
    writes.authorizeServiceOperation(UUID.fromString(context.tenantId()),APPROVAL_AUTHORITY,List.of(id,context.actorId()),()->true);
    store.finishApproval(context.tenantId(),id,context.actorId(),version,invocation,instance,result);
  }

  private void validateReferences(VerifiedTenantContext context,Notice command) {
    for(var line:command.lines()){
      var item=source.identity(context,line.item());
      if(!ReceivingLimit.acceptsNoticeUnit(item.baseUnitId(),line.baseUnitId()))throw invalid();
    }
  }

  private static Notice normalize(Notice notice) {
    if (notice==null) throw invalid();
    uuid(notice.id());
    uuid(notice.warehouseId());
    uuid(notice.ownerPartnerId());
    String number=notice.noticeNo()==null ? notice.id() : notice.noticeNo();
    if (!number.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
        || (number.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
            && !number.equalsIgnoreCase(notice.id()))) throw invalid();
    validateText(notice.remark(),500);
    validateText(notice.appointmentNo(),64);
    validateText(notice.plannedConveyance(),64);
    if(notice.driver()!=null){
      validateText(notice.driver().driverName(),64);
      validateText(notice.driver().driverPhone(),32);
      validateText(notice.driver().driverIdNumber(),64);
    }
    var lines=notice.lines();
    boolean legacy=lines==null;
    if (legacy) {
      lines=java.util.List.of(new NoticeLine(notice.id(),notice.item(),notice.baseUnitId(),notice.limit(),null,null));
    } else if (notice.item()!=null || notice.baseUnitId()!=null || notice.limit()!=null || lines.isEmpty() || lines.size()>100) {
      throw invalid();
    }
    var lineIds=new java.util.HashSet<String>();
    for (var line:lines) {
      if (line==null || line.item()==null || line.item().kind()==null) throw invalid();
      uuid(line.id());
      uuid(line.baseUnitId());
      if (!lineIds.add(line.id())) throw invalid();
      positiveQuantity(line.limit());
      if (line.plannedQuantity()!=null) positiveQuantity(line.plannedQuantity());
      validateText(line.remark(),500);
      validateText(line.contractNo(),64);
    }
    return new Notice(notice.id(),notice.warehouseId(),notice.ownerPartnerId(),
        legacy ? notice.item() : null,legacy ? notice.baseUnitId() : null,legacy ? notice.limit() : null,
        number,notice.expectedArrivalAt(),notice.remark(),java.util.List.copyOf(lines),
        notice.appointmentNo(),notice.plannedConveyance(),notice.driver());
  }

  /** 通过统一 FieldProtection.assertWritable 复核受限司机字段，拒绝以脱敏占位符或任意文本覆盖原文。 */
  private Driver checkDriverFields(VerifiedTenantContext context,Driver incoming,Driver existing) {
    var subject=AccessAuthorization.Subject.tenant(context.accountId(),context.tenantId(),context.memberId());
    var modes=fields.restrictions(subject,"warehousing.inbound");
    var old=existing==null?new Driver(null,null,null):existing;
    if(incoming==null)return old;
    if(!modes.isEmpty()){
      var submitted=new java.util.LinkedHashMap<String,Object>();
      if(incoming.driverName()!=null)submitted.put("driverName",incoming.driverName());
      if(incoming.driverPhone()!=null)submitted.put("driverPhone",incoming.driverPhone());
      if(incoming.driverIdNumber()!=null)submitted.put("driverIdNumber",incoming.driverIdNumber());
      var current=new java.util.LinkedHashMap<String,Object>();
      current.put("driverName",old.driverName());
      current.put("driverPhone",old.driverPhone());
      current.put("driverIdNumber",old.driverIdNumber());
      try{
        fields.assertWritable(subject,"warehousing.inbound",submitted,current);
      }catch(SecurityException denied){
        throw new Rejection(403,"INBOUND_FIELD_DENIED");
      }
    }
    return new Driver(driverValue(modes,"driverName",incoming.driverName(),old.driverName()),
        driverValue(modes,"driverPhone",incoming.driverPhone(),old.driverPhone()),
        driverValue(modes,"driverIdNumber",incoming.driverIdNumber(),old.driverIdNumber()));
  }

  private static String driverValue(java.util.Map<String,com.appnexus.platform.authorization.FieldSecurity.Mode> modes,
      String field,String incoming,String existing) {
    if(!modes.containsKey(field))return incoming;
    if(incoming!=null && !java.util.Objects.equals(incoming,existing))throw new Rejection(403,"INBOUND_FIELD_DENIED");
    return existing;
  }

  private static Notice withDriver(Notice n,Driver driver) {
    return new Notice(n.id(),n.warehouseId(),n.ownerPartnerId(),n.item(),n.baseUnitId(),n.limit(),
        n.noticeNo(),n.expectedArrivalAt(),n.remark(),n.lines(),n.appointmentNo(),n.plannedConveyance(),driver);
  }

  private <T>T authorized(AccessPlan plan,java.util.function.Supplier<T> work){
    return store.transaction(()->{
      writes.authorizeOperation(plan);
      return work.get();
    });
  }

  private AccessPlan require(VerifiedTenantContext context, InboundOperations operation) {
    if (context == null) throw denied();
    var subject = AccessAuthorization.Subject.tenant(context.accountId(), context.tenantId(), context.memberId());
    var plan=access.plan(subject, operation.permission(), operation.resource());
    if (!plan.tenantWide()) throw denied();
    return plan;
  }

  private static void validateText(String value,int limit) {
    if (value!=null && (value.isBlank() || !value.equals(value.strip())
        || value.codePointCount(0,value.length())>limit || value.codePoints().anyMatch(Character::isISOControl))) {
      throw invalid();
    }
  }

  private static void uuid(String value) {
    try {
      if (!UUID.fromString(value).toString().equals(value)) throw invalid();
    } catch (IllegalArgumentException | NullPointerException error) {
      throw invalid();
    }
  }

  private static void positiveQuantity(BigDecimal quantity) {
    if (quantity == null || quantity.signum() <= 0 || quantity.stripTrailingZeros().scale() > 12
        || quantity.precision() - quantity.scale() > 18) throw invalid();
  }

  private static Rejection invalid() { return new Rejection(400, "INBOUND_INPUT_INVALID"); }
  private static Rejection denied() { return new Rejection(403, "INBOUND_ACCESS_DENIED"); }
}
