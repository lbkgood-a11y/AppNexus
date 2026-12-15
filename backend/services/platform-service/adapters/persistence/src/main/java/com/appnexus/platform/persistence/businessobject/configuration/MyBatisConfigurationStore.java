package com.appnexus.platform.persistence.businessobject.configuration;

import com.appnexus.platform.businessobject.port.ConfigurationStore;
import java.util.List;
import java.util.Map;

/** 固定 SQL 的配置存储适配器；沿用原表、租户条件、行锁、版本及数据库审计约束。 */
public final class MyBatisConfigurationStore implements ConfigurationStore {
  private final ConfigurationMapper mapper;

  /** 仅对已通过范围校验的查询结果组装审计块，不从请求接收标识或账号。 */
  private static List<Map<String, Object>> audited(List<Map<String, Object>> rows) {
    return rows.stream().map(row -> {
      Map<String, Object> result = new java.util.LinkedHashMap<>(row);
      var audit = new java.util.LinkedHashMap<String, Object>();
      for (String key : List.of("createdBy", "createdAt", "updatedBy", "updatedAt")) {
        Object value = result.remove(key);
        audit.put(key, value instanceof java.sql.Timestamp time ? time.toInstant().toString() : value);
      }
      result.put("audit", audit);
      return result;
    }).toList();
  }
  private static final String DISPATCH="system.businessobject:dispatch";
  private final java.util.function.Supplier<com.appnexus.contracts.data.TransactionalBusinessEvents> events;
  private final com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations scheduled;
  private final java.util.function.Function<String, Map<String, Map<String, Integer>>> encoderSummaries;
  /** 事件发布与消费使用原平台事务门禁，延迟获取事件总线，避免启动期反向依赖。 */
  public MyBatisConfigurationStore(ConfigurationMapper mapper,com.appnexus.platform.authorization.ScopedWriteGate gate,
      java.util.function.Supplier<com.appnexus.contracts.data.TransactionalBusinessEvents> events,
      com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations scheduled){
    this(mapper,gate,events,scheduled,null);
  }
  /** 生产装配可额外注入只读编码器汇总查询，供租户工作台目录展示各对象编码配置状态。 */
  public MyBatisConfigurationStore(ConfigurationMapper mapper,com.appnexus.platform.authorization.ScopedWriteGate gate,
      java.util.function.Supplier<com.appnexus.contracts.data.TransactionalBusinessEvents> events,
      com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations scheduled,
      java.util.function.Function<String, Map<String, Map<String, Integer>>> encoderSummaries){
    this.mapper=mapper;this.gate=gate;this.events=events;this.scheduled=scheduled;this.encoderSummaries=encoderSummaries;
  }
  private final com.appnexus.platform.authorization.ScopedWriteGate gate;
  /** 生产装配使用真实事务授权门禁，未装配时拒绝扩展操作。 */
  public MyBatisConfigurationStore(ConfigurationMapper mapper,com.appnexus.platform.authorization.ScopedWriteGate gate){this(mapper,gate,null,null);}
  /** @param mapper 与用例事务共用 SqlSession 的固定 Mapper，不允许为单条写入另开事务 */
  public MyBatisConfigurationStore(ConfigurationMapper mapper) { this(mapper,null); }
  /** {@inheritDoc} */
  @Override public Boolean typeEnabled(String type) {
    return mapper.typeEnabled(type);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> publishedConfiguration(String tenant, String type) {
    return mapper.publishedConfiguration(tenant, type);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> typeState(String type) {
    return mapper.typeState(type);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> pageRelationshipState(String type) {
    return mapper.pageRelationshipState(type);
  }
  /** {@inheritDoc} */
  @Override public int createPageRelationships(String type, String relationships, String disabled, String actor) {
    return mapper.createPageRelationships(type, relationships, disabled, actor);
  }
  /** {@inheritDoc} */
  @Override public int updatePageRelationships(String relationships, String disabled, String actor, String type, long revision) {
    return mapper.updatePageRelationships(relationships, disabled, actor, type, revision);
  }
  /** {@inheritDoc} */
  @Override public int appendEntryControl(String type, String operation, boolean enabled, String reason, String actor) {
    return mapper.appendEntryControl(type, operation, enabled, reason, actor);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> disabledOperations(String type) {
    return mapper.disabledOperations(type);
  }
  /** {@inheritDoc} */
  @Override public int ensureType(String type) {
    return mapper.ensureType(type);
  }
  /** {@inheritDoc} */
  @Override public int updateTypeState(boolean enabled, String type, long revision) {
    return mapper.updateTypeState(enabled, type, revision);
  }
  /** {@inheritDoc} */
  @Override public Map<String, Integer> activeGrantCounts(String actor) {
    var counts = new java.util.LinkedHashMap<String, Integer>();
    for (var row : mapper.activeGrantCounts(actor)) {
      if (row.get("objectType") instanceof String type && row.get("grantCount") instanceof Number n) {
        counts.put(type, n.intValue());
      }
    }
    return Map.copyOf(counts);
  }
  /** {@inheritDoc} */
  @Override public Map<String, Object> allDisabledOperations(String actor) {
    var result = new java.util.LinkedHashMap<String, Object>();
    for (var row : mapper.allDisabledOperations(actor)) {
      if (row.get("objectType") instanceof String type && row.get("disabledOperations") != null) {
        result.put(type, row.get("disabledOperations"));
      }
    }
    return Map.copyOf(result);
  }
  /** {@inheritDoc} */
  @Override public void authorizeTenantCatalog(String tenant, java.util.function.BooleanSupplier allowed) {
    if (gate == null) throw new SecurityException();
    var id = java.util.UUID.fromString(tenant);
    gate.authorizeServiceRead(id, "business.object.configuration:manage", List.of(tenant), allowed);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> tenantConfigurations(String tenant) {
    return mapper.tenantConfigurations(tenant);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> tenantLatestCreations(String tenant) {
    return mapper.tenantLatestCreations(tenant);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> tenantExtensionSummaries(String tenant) {
    return mapper.tenantExtensionSummaries(tenant);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> tenantLatestOperationPlans(String tenant) {
    return mapper.tenantLatestOperationPlans(tenant);
  }
  /** {@inheritDoc} */
  @Override public Map<String, Map<String, Integer>> tenantEncoderSummaries(String tenant) {
    return encoderSummaries == null ? Map.of() : encoderSummaries.apply(tenant);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> tenantGrants(String actor, String type) {
    return audited(mapper.tenantGrants(actor, type));
  }
  /** {@inheritDoc} */
  @Override public int saveTenantGrant(String tenant, String type, boolean enabled) {
    return mapper.saveTenantGrant(tenant, type, enabled);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> configuration(String tenant, String type) {
    return audited(mapper.configuration(tenant, type));
  }
  /** {@inheritDoc} */
  @Override public int createDraft(String tenant, String type, String draft) {
    return mapper.createDraft(tenant, type, draft);
  }
  /** {@inheritDoc} */
  @Override public int updateDraft(String draft, String tenant, String type, long revision) {
    return mapper.updateDraft(draft, tenant, type, revision);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> lockConfiguration(String tenant, String type) {
    return mapper.lockConfiguration(tenant, type);
  }
  /** {@inheritDoc} */
  @Override public int appendConfigurationVersion(String tenant, String type, int version, int descriptorVersion, String bindings, String actor) {
    return mapper.appendConfigurationVersion(tenant, type, version, descriptorVersion, bindings, actor);
  }
  /** {@inheritDoc} */
  @Override public int publishConfiguration(String draft, String published, int version, String tenant, String type) {
    return mapper.publishConfiguration(draft, published, version, tenant, type);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> resolutionByRequest(String tenant, String actor, String request) {
    return mapper.resolutionByRequest(tenant, actor, request);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> sharePublishedConfiguration(String tenant, String type) {
    return mapper.sharePublishedConfiguration(tenant, type);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> configurationVersions(String tenant, String type) {
    return audited(mapper.configurationVersions(tenant, type));
  }
  /** {@inheritDoc} */
  @Override public Integer descriptorVersion(String tenant, String type, Object version) {
    return mapper.descriptorVersion(tenant, type, version);
  }
  /** {@inheritDoc} */
  @Override public int createResolution(String id, String tenant, String actor, String request, String type, String object, long basis, Object version, String definition, Integer definitionVersion, String facts, String operation, String service, String scene, String contract) {
    return mapper.createResolution(id, tenant, actor, request, type, object, basis, version, definition, definitionVersion, facts, operation, service, scene, contract);
  }
  /** {@inheritDoc} */
  @Override public Map<String, Object> requiredResolutionByRequest(String tenant, String actor, String request) {
    return mapper.requiredResolutionByRequest(tenant, actor, request);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> publishedConfigurationState(String tenant, String type) {
    return mapper.publishedConfigurationState(tenant, type);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> resolutionById(String tenant, String actor, String id) {
    return mapper.resolutionById(tenant, actor, id);
  }
  /** {@inheritDoc} */
  @Override public Boolean tenantGranted(String tenant, String type) {
    return mapper.tenantGranted(tenant, type);
  }
  /** {@inheritDoc} */
  @Override public int appendAudit(String tenant, String actor, String type, String action) {
    return mapper.appendAudit(tenant, actor, type, action);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String,Object>> studioFields(String tenant, String type) { return mapper.studioFields(tenant, type); }
  /** {@inheritDoc} */
  @Override public List<Map<String,Object>> lockExtension(String tenant, String type, String key) { return mapper.lockExtension(tenant, type, key); }
  /** {@inheritDoc} */
  @Override public int addExtension(String tenant, String type, String key, String kind, String label, String actor) { return mapper.addExtension(tenant, type, key, kind, label, actor); }
  /** {@inheritDoc} */
  @Override public int changeLink(String label,String tenant, String type, String kind, String actor, long revision) { return mapper.changeLink(label,tenant, type, kind, actor, revision); }
  /** {@inheritDoc} */
  @Override public List<Map<String,Object>> studioRuns(String tenant, String type) { return mapper.studioRuns(tenant, type); }
  /** {@inheritDoc} */
  @Override public int recordRun(String tenant, String type, String request, String operation, long revision, String result, String actor) { return mapper.recordRun(tenant, type, request, operation, revision, result, actor); }
  /** {@inheritDoc} */
  @Override public List<Map<String,Object>> extensionValues(String tenant, String type, String record) { return mapper.extensionValues(tenant, type, record); }
  /** {@inheritDoc} */
  @Override public int addValue(String tenant, String type, String record, String key, String value, String actor) { return mapper.addValue(tenant, type, record, key, value, actor); }
  /** {@inheritDoc} */
  @Override public int changeValue(String tenant, String type, String record, String key, String value, String actor, long revision) { return mapper.changeValue(tenant, type, record, key, value, actor, revision); }

  /** {@inheritDoc} */
  @Override public void authorizeStudio(String tenant,String type,String record,boolean write,java.util.function.BooleanSupplier allowed){
    if(gate==null)throw new SecurityException();
    var keys=record==null?List.of(type):List.of(type,record);
    var id=java.util.UUID.fromString(tenant);
    gate.authorizeServiceRead(id,"business.object.configuration:manage",keys,allowed);
    if(write)gate.authorizeServiceOperation(id,"business.object.configuration:manage",keys,allowed);
  }

  /** {@inheritDoc} */
  @Override public Long lockValueRevision(String tenant,String type,String record,String key){
    return mapper.lockValueRevision(tenant,type,record,key);
  }

  /** {@inheritDoc} */
  @Override public List<Map<String,Object>> creationHistory(String tenant,String type,boolean lock){
    return mapper.creationHistory(tenant,type,lock);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String,Object>> liveCreation(String tenant,String type,java.util.function.BooleanSupplier allowed){
    gate.authorizeServiceRead(java.util.UUID.fromString(tenant),"system.businessobject:created",List.of(type),allowed);
    return mapper.liveCreation(tenant,type);
  }
  /** {@inheritDoc} */
  @Override public int insertCreation(String tenant,String type,String actor,
      com.appnexus.platform.businessobject.BusinessObjectManagement.CreationRule rule,String json){
    try{return mapper.insertCreation(tenant,type,actor,rule,json);}
    catch(org.springframework.dao.DuplicateKeyException conflict){return 0;}
  }
  /** {@inheritDoc} */
  @Override public void appendCreationRun(String tenant,String type,String record,String operation,String actor,
      long revision,String result,java.util.function.BooleanSupplier allowed){
    gate.authorizeServiceOperation(java.util.UUID.fromString(tenant),"system.businessobject:created",
        List.of(type,record,operation,actor),allowed);
    mapper.appendCreationRun(tenant,type,record,operation,actor,revision,result);
  }

  /** {@inheritDoc} */
  @Override public Map<String,Object> operationPlan(String tenant,String type,String op){return mapper.operationPlan(tenant,type,op);}
  /** {@inheritDoc} */
  @Override public int appendOperation(String tenant,String type,String op,long revision,String json,String actor){
    try{return mapper.appendOperation(tenant,type,op,revision,json,actor);}
    catch(org.springframework.dao.DuplicateKeyException conflict){return 0;}
  }
  /** {@inheritDoc} */
  @Override public Map<String,Object> livePlan(String tenant,String type,String op,java.util.function.BooleanSupplier allowed){
    gate.authorizeServiceRead(java.util.UUID.fromString(tenant),DISPATCH,List.of(type,op),allowed);
    return mapper.livePlan(tenant,type,op);
  }
  /** {@inheritDoc} */
  @Override public void enqueueAction(String tenant,Job job){
    var id=java.util.UUID.randomUUID();
    var owner=java.util.UUID.fromString(tenant);
    var event=events.get().publish(owner,com.appnexus.contracts.data.TransactionalBusinessEvents.Type.OBJECT_ACTION,id);
    gate.authorizeServiceOperation(owner,DISPATCH,List.of(id.toString(),event.toString()),()->{
      scheduled.require("BusinessObject.dispatchOperation",DISPATCH);return true;
    });
    if(mapper.enqueueAction(tenant,id.toString(),event.toString(),job)!=1)throw new IllegalStateException("ACTION_QUEUE_FAILED");
  }
  /** {@inheritDoc} */
  @Override public Map<String,Object> lockAction(DeliveryKey key){
    gate.authorizeServiceOperation(java.util.UUID.fromString(key.tenant()),DISPATCH,List.of(key.id(),key.event()),()->{
      scheduled.require("BusinessObject.dispatchOperation",DISPATCH);return true;
    });
    return mapper.lockAction(key.tenant(),key.id(),key.event());
  }
  /** {@inheritDoc} */
  @Override public Map<String,Object> previousAction(DeliveryKey key){
    return mapper.previousAction(key.tenant(),key.id(),key.event());
  }
  /** {@inheritDoc} */
  @Override public void completeAction(DeliveryKey key,String result,String target,Long version){
    if(mapper.completeAction(key.tenant(),key.id(),key.event(),result,target,version)!=1)
      throw new IllegalStateException("ACTION_RECEIPT_CONFLICT");
  }
  /** {@inheritDoc} */
  @Override public List<Map<String,Object>> actionRuns(String tenant,String type){return mapper.actionRuns(tenant,type);}

  /** 只在平台调度或来源事务内绑定本批次，禁止浏览器提供批次写许可。 */
  private void permitBatch(String tenant,String batch){
    gate.authorizeServiceOperation(java.util.UUID.fromString(tenant),DISPATCH,List.of(batch),()->{
      scheduled.require("BusinessObject.dispatchOperation",DISPATCH);return true;
    });
  }
  /** {@inheritDoc} */
  @Override public void startBatch(String tenant,String batch,String trace,String actor,int remaining){
    permitBatch(tenant,batch);
    if(mapper.startBatch(tenant,batch,trace,actor,remaining)!=1)throw new IllegalStateException("ACTION_BATCH_CONFLICT");
  }
  /** {@inheritDoc} */
  @Override public Map<String,Object> arrive(DeliveryKey key,String batch,int stage,boolean failure){
    permitBatch(key.tenant(),batch);
    if(mapper.arrive(key.tenant(),batch,stage,failure?1:0)!=1)throw new IllegalStateException("ACTION_JOIN_CONFLICT");
    return mapper.joined(key.tenant(),batch);
  }
  /** {@inheritDoc} */
  @Override public void advance(DeliveryKey key,String batch,int stage,int remaining,String state){
    if(mapper.advance(key.tenant(),batch,stage,remaining,state)!=1)throw new IllegalStateException("ACTION_JOIN_CONFLICT");
  }
  /** {@inheritDoc} */
  @Override public List<Map<String,Object>> undoCandidates(DeliveryKey key,String batch){
    return mapper.undoCandidates(key.tenant(),batch);
  }
  /** {@inheritDoc} */
  @Override public Map<String,Object> originalAction(DeliveryKey key){
    return mapper.originalAction(key.tenant(),key.id(),key.event());
  }
  /** {@inheritDoc} */
  @Override public List<Map<String,Object>> deliveryReceipts(String tenant,String type,String trace,String source,String eventType,String subject,java.util.function.BooleanSupplier allowed){
    gate.authorizeServiceRead(java.util.UUID.fromString(tenant),"business.object.configuration:manage",
        List.of(type,trace,source,eventType,subject),allowed);
    return mapper.deliveryReceipts(tenant,type,trace,source,eventType,subject);
  }
  /** {@inheritDoc} */
  @Override public List<Map<String,Object>> traceRows(String tenant,String type,String trace){
    var nodes=mapper.traceRows(tenant,type,trace);
    if(nodes.isEmpty())return nodes;
    var attempts=mapper.traceAttempts(tenant,type,trace).stream().collect(java.util.stream.Collectors.groupingBy(
        row->(String)row.get("eventId")));
    for(var node:nodes)node.put("history",attempts.getOrDefault(node.get("eventId"),List.of()));
    return nodes;
  }
}
