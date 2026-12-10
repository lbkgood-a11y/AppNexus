package com.appnexus.platform;

import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.platform.businessobject.BusinessObjectManagement;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 经真实租户会话、统一执行门禁和数据库验证并行操作，测试数据仅存在于隔离容器。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("local")
class OperationPlanIntegrationTest extends DatabaseTestSupport {
  @Autowired com.appnexus.platform.security.ReliableEvents events;
  @Autowired com.appnexus.platform.security.ScheduledObjectOperations scheduled;
  @Autowired List<com.appnexus.contracts.data.TransactionalBusinessEvents.Consumer> consumers;
  @Autowired JdbcTemplate jdbc;
  @Autowired MockMvc mvc;
  @Autowired MyBatisPlatformAdministration administration;
  @Autowired BusinessObjectManagement objects;
  @org.springframework.boot.test.web.server.LocalServerPort int port;

  private UUID account(){
    UUID id=UUID.randomUUID();
    jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,'编排测试','unused')",
        id.toString(),"parallel-"+id);
    return id;
  }
  private Cookie session(UUID account,UUID tenant)throws Exception{
    return mvc.perform(post("/bff/tenants/current").with(authenticated(account.toString(),0)).with(csrf())
        .contentType("application/json").content("{\"tenantId\":\""+tenant+"\"}"))
        .andExpect(status().isOk()).andReturn().getResponse().getCookie("JSESSIONID");
  }
  private String url(String type){return "/api/business-objects/"+type+"/operation-plans";}
  private void publish(Cookie cookie,String type,String body,int expected)throws Exception{
    mvc.perform(put(url(type)).cookie(cookie).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().is(expected));
  }
  private void drain(){
    new com.appnexus.platform.security.AuthorityEventWorker(events,scheduled,true,consumers).process();
  }
  private int areas(String tenant,String parent){
    return jdbc.queryForObject("SELECT COUNT(*) FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND parent_code=?",Integer.class,tenant,parent);
  }
  private String plan(String trigger,String branches){
    return """
      {"trigger":"%s","enabled":true,"revision":-1,"sourceVersion":9,"branches":[%s]}
      """.formatted(trigger,branches);
  }
  private String branch(String slot,String operator,String field,String expected,String action,String mapping,String suffix){
    return """
      {"slot":"%s","operator":"%s","field":"%s","expected":"%s","target":"StorageArea",
       "action":"%s","targetVersion":2,"mapping":{%s},"codeSuffix":"%s","nameSuffix":""}
      """.formatted(slot,operator,field,expected,action,mapping,suffix);
  }
  private void create(Cookie owner,String code,String capacity)throws Exception{
    mvc.perform(post("/api/master-data/warehouse").cookie(owner).with(csrf()).contentType("application/json")
        .content("""
          {"code":"%s","name":"来源仓","attributes":{"capacity":"%s"},"version":0}
          """.formatted(code,capacity))).andExpect(status().isOk());
  }

  /** 真实投递验证多命中、默认分支、不同目标操作、停用和未授权隔离。 */
  @Test void parallelRulesUseOnlyLinkedRecords()throws Exception{
    administration.initializeAdministrator("admin-test");
    UUID admin=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",String.class));
    UUID ownerId=account(),guestId=account(),outsider=account();
    UUID tenant=administration.createTenant(admin,UUID.randomUUID(),"并行编排验收",ownerId).id();
    UUID foreign=administration.createTenant(admin,UUID.randomUUID(),"并行隔离",outsider).id();
    administration.addMember(admin,tenant,guestId);
    String t=tenant.toString();
    var platform=new Context(null,admin.toString(),UUID.randomUUID().toString());
    mvc.perform(get("/bff/platform/business-objects/capabilities").with(authenticated(admin.toString(),0)))
        .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.code=='RELIABLE_EVENTS')].state")
            .value(org.hamcrest.Matchers.hasItem("INSTALLED")));
    mvc.perform(get("/bff/platform/business-objects/capabilities").with(authenticated(guestId.toString(),0)))
        .andExpect(status().isForbidden());
    for(var type:List.of("Warehouse","StorageArea","StorageLocation","CountryRegion","Subdivision")){
      var state=objects.catalog(platform,true).stream().filter(row->
        ((com.appnexus.contracts.businessobject.BusinessObjects.Descriptor)row.get("descriptor")).objectType().equals(type)).findFirst().orElseThrow();
      if(!Boolean.TRUE.equals(state.get("enabled")))objects.activate(platform,type,((Number)state.get("revision")).longValue(),true);
      objects.grant(platform,type,t,true);
    }
    Cookie owner=session(ownerId,tenant),guest=session(guestId,tenant),other=session(outsider,foreign);
    String fields="\"code\":\"code\",\"name\":\"name\",\"parentCode\":\"code\",\"capacity\":\"capacity\"";
    String primary=branch("main","GE","capacity","10","create",fields,"-A");
    String second=branch("reserve","STARTS_WITH","code","P","create",fields,"-B");
    String fallback=branch("fallback","ELSE","","","create",fields,"-C");
    String rule=plan("create",String.join(",",primary,second,fallback));
    mvc.perform(put(url("Warehouse")).cookie(owner).contentType("application/json").content(rule)).andExpect(status().isForbidden());
    publish(guest,"Warehouse",rule,403);
    publish(other,"Warehouse",rule,403);
    publish(owner,"Warehouse",rule.replace("capacity","phone"),400);
    publish(owner,"Warehouse",rule.replace("GE","SCRIPT"),400);
    publish(owner,"Warehouse",rule.replace("reserve","main"),400);
    publish(owner,"Warehouse",rule.replace("-B","-A"),400);
    publish(owner,"Warehouse",rule.replace("StorageArea","Warehouse"),400);
    publish(owner,"Warehouse",rule.replace("StorageArea","Account"),400);
    publish(owner,"Warehouse",rule.replace("targetVersion\":2","targetVersion\":1"),409);
    publish(owner,"Warehouse",rule,200);
    publish(owner,"Warehouse",rule,409);
    String patch=branch("main","ALWAYS","","","update","\"name\":\"name\"","");
    String disable=branch("reserve","ALWAYS","","","setStatus","\"enabled\":\"false\"","");
    publish(owner,"Warehouse",plan("update",patch.replace("\"name\":\"name\"","\"id\":\"code\"")),400);
    publish(owner,"Warehouse",plan("update",patch+","+disable),200);
    create(owner,"P500","10.000000");
    create(owner,"SMALL","2");
    create(other,"P500","21");
    assertThat(areas(t,"P500")).isZero();
    parallelDrain();drain();
    assertThat(areas(t,"P500")).isEqualTo(2);
    assertThat(areas(t,"SMALL")).isEqualTo(1);
    assertThat(areas(foreign.toString(),"P500")).isZero();
    assertThat(jdbc.queryForObject("SELECT code FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND parent_code='SMALL'",String.class,t)).isEqualTo("SMALL-C");
    String id=jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM md_warehouse WHERE tenant_id=UUID_TO_BIN(?) AND code='P500'",String.class,t);
    mvc.perform(put("/api/master-data/warehouse/"+id).cookie(owner).with(csrf()).contentType("application/json")
       .content("""
           {"code":"P500","name":"变更仓名","attributes":{"capacity":"10"},"version":0}
           """)).andExpect(status().isOk());
    drain();
    assertThat(jdbc.queryForObject("SELECT name FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code='P500-A'",String.class,t)).isEqualTo("变更仓名");
    assertThat(jdbc.queryForObject("SELECT enabled FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code='P500-B'",Boolean.class,t)).isFalse();
    // 外部编辑推进目标版本，后续同步不得用配置值覆盖。
    String area=jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code='P500-A'",String.class,t);
    mvc.perform(put("/api/master-data/storage-area/"+area).cookie(owner).with(csrf()).contentType("application/json")
        .content("""
          {"code":"P500-A","name":"人工修订","version":1,"attributes":{"parentCode":"P500"}}
          """)).andExpect(status().isOk());
    mvc.perform(put("/api/master-data/warehouse/"+id).cookie(owner).with(csrf()).contentType("application/json")
        .content("""
          {"code":"P500","name":"新仓名","version":1,"attributes":{"capacity":"10"}}
          """)).andExpect(status().isOk());
    drain();
    assertThat(jdbc.queryForObject("SELECT name FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code='P500-A'",String.class,t)).isEqualTo("人工修订");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_action_job WHERE tenant_id=UUID_TO_BIN(?) AND result_code='TARGET_CHANGED'",Integer.class,t)).isEqualTo(1);
    // 真实唯一键冲突只阻断一个目标，移除冲突后由原平台租约重试，已提交的兄弟不重放。
    create(owner,"PFAIL","20");
    mvc.perform(post("/api/master-data/storage-area").cookie(owner).with(csrf()).contentType("application/json")
        .content("""
          {"code":"PFAIL-B","name":"模拟编码占用","version":0,"attributes":{"parentCode":"PFAIL"}}
          """)).andExpect(status().isOk());
    drain();
    assertThat(areas(t,"PFAIL")).isEqualTo(2);
    assertThat(jdbc.update("UPDATE md_storage_area SET code='CONFLICT-RESOLVED' WHERE tenant_id=UUID_TO_BIN(?) AND code='PFAIL-B'",t)).isEqualTo(1);
    assertThat(jdbc.update("""
      UPDATE platform_event_delivery d JOIN business_object_action_job j ON d.event_id=j.event_id AND j.tenant_id=d.tenant_id
      SET d.available_at=CURRENT_TIMESTAMP(6) WHERE j.tenant_id=UUID_TO_BIN(?) AND d.status='PENDING'
      """,t)).isEqualTo(1);
    drain();
    assertThat(areas(t,"PFAIL")).isEqualTo(3);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code='PFAIL-A'",Integer.class,t)).isEqualTo(1);
    create(owner,"PREVOKE","20");
    objects.grant(platform,"StorageArea",t,false);
    drain();
    assertThat(areas(t,"PREVOKE")).isZero();
    objects.grant(platform,"StorageArea",t,true);
    create(owner,"PENDING5","20");
    publish(owner,"Warehouse","{\"trigger\":\"create\",\"revision\":0,\"enabled\":false,\"sourceVersion\":9,\"branches\":[]}",200);
    drain();
    assertThat(areas(t,"PENDING5")).isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_action_job WHERE tenant_id=UUID_TO_BIN(?) AND result_code='PLAN_CHANGED'",Integer.class,t)).isEqualTo(2);
    mvc.perform(get(url("Warehouse")).cookie(owner)).andExpect(status().isOk())
       .andExpect(jsonPath("$.runs.length()").value(13)).andExpect(jsonPath("$.runs[0].sourceId").doesNotExist());
    mvc.perform(get(url("Warehouse")).cookie(other)).andExpect(status().isForbidden());
    // 启停也可作为来源。两次状态变化都入队，落后的版本不得再执行。
    String statusRule=branch("entry","ALWAYS","","","create",fields,"-S");
    publish(owner,"Warehouse",plan("setStatus",statusRule),200);
    create(owner,"STATE5","9");
    String stateId=jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM md_warehouse WHERE tenant_id=UUID_TO_BIN(?) AND code='STATE5'",String.class,t);
    for(int v=0;v<2;v++){
      mvc.perform(put("/api/master-data/warehouse/"+stateId+"/status").cookie(owner).with(csrf())
          .contentType("application/json").content("""
              {"enabled":%s,"version":%d}
              """.formatted(v==1,v)))
          .andExpect(status().isOk());
    }
    drain();
    assertThat(areas(t,"STATE5")).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_action_job WHERE tenant_id=UUID_TO_BIN(?) AND result_code='SOURCE_CHANGED'",Integer.class,t)).isEqualTo(1);
    verifyIndependentTargets(owner,t);
    verifyStages(owner,other,t,fields);
  }

  /** 同一事件跨两个不同目标类型，各目标仅接收自己的字段契约。 */
  private void verifyIndependentTargets(Cookie owner,String tenant)throws Exception{
    String regional=branch("region","ALWAYS","","","create",
        "\"code\":\"code\",\"name\":\"name\",\"parentCode\":\"code\"","-01")
        .replace("StorageArea","Subdivision").replace("targetVersion\":2","targetVersion\":1");
    String warehouse=branch("depot","ALWAYS","","","create",
        "\"code\":\"code\",\"name\":\"name\"","-WH")
        .replace("StorageArea","Warehouse").replace("targetVersion\":2","targetVersion\":9");
    publish(owner,"CountryRegion",plan("create",regional+","+warehouse).replace("sourceVersion\":9","sourceVersion\":1"),200);
    mvc.perform(post("/api/master-data/country-region").cookie(owner).with(csrf()).contentType("application/json")
        .content("""
            {"code":"ZONE5","name":"并行地区","attributes":{"parentCode":"continent:AS"},"version":0}
            """)).andExpect(status().isOk());
    parallelDrain();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM md_warehouse WHERE tenant_id=UUID_TO_BIN(?) AND code='ZONE5-WH'",
        Integer.class,tenant)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT country_code FROM md_subdivision WHERE tenant_id=UUID_TO_BIN(?) AND code='ZONE5-01'",
        String.class,tenant)).isEqualTo("ZONE5");
  }

  /** 用真实调度器的两个通道同时进入消费事务；屏障只观察两条真实投递，不替换业务处理器。 */
  private void parallelDrain()throws Exception{
    var barrier=new java.util.concurrent.CyclicBarrier(2);
    var entered=new java.util.concurrent.atomic.AtomicInteger();
    var handler=consumers.stream().filter(c->"object-action".equals(c.consumerId())).findFirst().orElseThrow();
    var probe=new com.appnexus.contracts.data.TransactionalBusinessEvents.Consumer(){
      public java.util.Set<com.appnexus.contracts.data.TransactionalBusinessEvents.Type> types(){return handler.types();}
      public String consumerId(){return handler.consumerId();}
      public void consume(com.appnexus.contracts.data.TransactionalBusinessEvents.Delivery event){
        if(entered.incrementAndGet()<=2){
          try{barrier.await(10,java.util.concurrent.TimeUnit.SECONDS);}
          catch(Exception error){throw new AssertionError("并行投递未能同时进入事务",error);}
        }
        handler.consume(event);
      }
    };
    var worker=new com.appnexus.platform.security.AuthorityEventWorker(events,scheduled,true,List.of(probe));
    try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
      var a=pool.submit(worker::processFirst);
      var b=pool.submit(worker::processSecond);
      a.get(25,java.util.concurrent.TimeUnit.SECONDS);
      b.get(25,java.util.concurrent.TimeUnit.SECONDS);
    }
    assertThat(entered.get()).isGreaterThanOrEqualTo(2);
  }

  /** 每一级的条件独立计算，已结束的分支重复投递不得再次推进汇聚。 */
  private String atStage(String branch,int stage,boolean undo){
    return branch.replace("{\"slot\"", "{\"stage\":"+stage+",\"compensate\":"+undo+",\"slot\"");
  }

  private String trace(String tenant,String code){
    return jdbc.queryForObject("""
      SELECT DISTINCT BIN_TO_UUID(j.trace_id) FROM business_object_action_job j
      JOIN md_warehouse w ON j.tenant_id=w.tenant_id AND j.source_id=w.id
      WHERE w.tenant_id=UUID_TO_BIN(?) AND w.code=? AND j.source_type='Warehouse'
      """,String.class,tenant,code);
  }

  /** 真实多级汇聚、链路隔离、下游嵌套追踪、永久失败补偿及人工编辑保护。 */
  private void verifyStages(Cookie owner,Cookie other,String t,String fields)throws Exception{
    String a=atStage(branch("one","ALWAYS","","","create",fields,"-1"),1,true);
    String b=atStage(branch("two","ALWAYS","","","create",fields,"-2"),1,false);
    String c=atStage(branch("three","ALWAYS","","","create",fields,"-3"),2,false);
    String d=atStage(branch("four","ELSE","","","create",fields,"-4"),3,false);
    String joined=plan("create",String.join(",",a,b,c,d)).replace("revision\":-1","revision\":1");
    publish(owner,"Warehouse",joined.replace("stage\":2","stage\":3"),400);
    publish(owner,"Warehouse",joined.replace("stage\":2","stage\":5"),400);
    publish(owner,"Warehouse",joined,200);
    create(owner,"JOIN6","11");
    String trace=trace(t,"JOIN6");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_action_job WHERE trace_id=UUID_TO_BIN(?)",Integer.class,trace)).isEqualTo(2);
    parallelDrain();drain();drain();
    assertThat(areas(t,"JOIN6")).isEqualTo(4);
    assertThat(jdbc.queryForObject("SELECT state FROM business_object_action_batch WHERE id=UUID_TO_BIN(?)",String.class,trace)).isEqualTo("DONE");
    String path=url("Warehouse")+"/traces/"+trace;
    mvc.perform(get(path).cookie(owner)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4))
      .andExpect(jsonPath("$[0].sourceId").doesNotExist()).andExpect(jsonPath("$[0].targetId").doesNotExist());
    mvc.perform(get(path).cookie(other)).andExpect(status().isForbidden());
    mvc.perform(get(url("StorageArea")+"/traces/"+trace).cookie(owner)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());

    // 第二级使用超长编码触发真实业务拒绝，第三级不得执行。第一级仅撤销选择了补偿的分支。
    String broken=joined.replace("revision\":1","revision\":2").replace("-3\"","-TOOLONG\"");
    publish(owner,"Warehouse",broken,200);
    String longCode="L".repeat(61);
    create(owner,longCode,"12");
    drain();drain();
    String failed=trace(t,longCode);
    assertThat(areas(t,longCode)).isEqualTo(2);
    assertThat(jdbc.queryForObject("SELECT state FROM business_object_action_batch WHERE id=UUID_TO_BIN(?)",String.class,failed)).isEqualTo("COMPENSATED");
    assertThat(jdbc.queryForObject("SELECT enabled FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code=?",Boolean.class,t,longCode+"-1")).isFalse();
    assertThat(jdbc.queryForObject("SELECT enabled FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code=?",Boolean.class,t,longCode+"-2")).isTrue();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_action_job WHERE trace_id=UUID_TO_BIN(?) AND stage_no=0",Integer.class,failed)).isEqualTo(1);
    mvc.perform(get(url("Warehouse")+"/traces/"+failed).cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.resultCode=='COMPENSATED')]").isNotEmpty())
        .andExpect(jsonPath("$[?(@.stageNo==3)]").isEmpty());

    String conflict="C".repeat(61);
    create(owner,conflict,"12");
    consumeOne();consumeOne();
    String areaId=jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code=?",String.class,t,conflict+"-1");
    mvc.perform(put("/api/master-data/storage-area/"+areaId).cookie(owner).with(csrf()).contentType("application/json")
        .content("""
          {"code":"%s-1","name":"人工保护","version":0,"attributes":{"parentCode":"%s"}}
          """.formatted(conflict,conflict))).andExpect(status().isOk());
    drain();drain();
    assertThat(jdbc.queryForObject("SELECT state FROM business_object_action_batch WHERE id=UUID_TO_BIN(?)",String.class,trace(t,conflict))).isEqualTo("REVIEW");
    assertThat(jdbc.queryForObject("SELECT enabled FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",Boolean.class,t,areaId)).isTrue();

    String child=plan("create",branch("nested","ALWAYS","","","create",fields,"-P"))
        .replace("sourceVersion\":9","sourceVersion\":2").replace("StorageArea","StorageLocation");
    publish(owner,"StorageArea",child,200);
    publish(owner,"Warehouse",joined.replace("revision\":1","revision\":3"),200);
    create(owner,"TREE6","15");
    drain();drain();
    String tree=trace(t,"TREE6");
    mvc.perform(get(url("Warehouse")+"/traces/"+tree).cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(8))
        .andExpect(jsonPath("$[0].history[0].attemptNo").value(1))
        .andExpect(jsonPath("$[0].history[0].outcome").value("DONE"));
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_action_job WHERE trace_id=UUID_TO_BIN(?) AND parent_event_id IS NOT NULL",
        Integer.class,tree)).isEqualTo(4);
  }

  /** 逐条领取，以便在汇聚与后续补偿之间注入真实人工修改。 */
  private void consumeOne(){
    var event=events.claimAction().orElseThrow();
    var handler=consumers.stream().filter(c->"object-action".equals(c.consumerId())).findFirst().orElseThrow();
    var delivery=new com.appnexus.contracts.data.TransactionalBusinessEvents.Delivery(event.id(),event.tenant(),
        com.appnexus.contracts.data.TransactionalBusinessEvents.Type.OBJECT_ACTION,UUID.fromString(event.aggregate()));
    assertThat(events.consume(event,event.consumer(),event.tenant(),()->handler.consume(delivery))).isTrue();
    assertThat(events.consume(event,event.consumer(),event.tenant(),()->handler.consume(delivery))).isFalse();
  }
}
