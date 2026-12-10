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

/** 经真实租户会话、统一执行门禁和数据库验证创建事件，测试数据仅存在于隔离容器。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("local")
class CreationAutomationIntegrationTest extends DatabaseTestSupport {
  @Autowired JdbcTemplate jdbc;
  @Autowired MockMvc mvc;
  @Autowired MyBatisPlatformAdministration administration;
  @Autowired BusinessObjectManagement objects;
  @Autowired com.appnexus.platform.security.ReliableEvents events;
  @Autowired com.appnexus.platform.security.ScheduledObjectOperations scheduled;
  @Autowired List<com.appnexus.contracts.data.TransactionalBusinessEvents.Consumer> consumers;
  @org.springframework.boot.test.web.server.LocalServerPort int port;

  private UUID account(){
    UUID id=UUID.randomUUID();
    jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,'编排测试','unused')",
        id.toString(),"creation-"+id);
    return id;
  }
  private Cookie session(UUID account,UUID tenant)throws Exception{
    return mvc.perform(post("/bff/tenants/current").with(authenticated(account.toString(),0)).with(csrf())
        .contentType("application/json").content("{\"tenantId\":\""+tenant+"\"}"))
        .andExpect(status().isOk()).andReturn().getResponse().getCookie("JSESSIONID");
  }
  private String url(String type){return "/api/business-objects/"+type+"/creation-plan";}
  private void publish(Cookie cookie,String type,String body,int expected)throws Exception{
    mvc.perform(put(url(type)).cookie(cookie).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().is(expected));
  }
  private void warehouse(Cookie cookie,String code,int expected)throws Exception{
    mvc.perform(post("/api/master-data/warehouse").cookie(cookie).with(csrf()).contentType("application/json")
        .content("""
            {"code":"%s","name":"来源仓","attributes":{"capacity":"32.5"},"version":0}
            """.formatted(code))).andExpect(status().is(expected));
  }
  private int count(String tenant,String code){
    return jdbc.queryForObject("SELECT COUNT(*) FROM md_warehouse WHERE tenant_id=UUID_TO_BIN(?) AND code=?",Integer.class,tenant,code);
  }

  /** 两条连续规则与独立地理链路同时生效，撤销、冲突、未授权、字段注入均不得留下半成品。 */
  @Test void realCreationChainsAreScopedAndAtomic() throws Exception{
    administration.initializeAdministrator("admin-test");
    UUID admin=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",String.class));
    UUID a=account(),b=account(),ordinary=account();
    UUID tenant=administration.createTenant(admin,UUID.randomUUID(),"自动编排",a).id();
    UUID other=administration.createTenant(admin,UUID.randomUUID(),"隔离租户",b).id();
    administration.addMember(admin,tenant,ordinary);
    Cookie owner=session(a,tenant),foreign=session(b,other),limited=session(ordinary,tenant);
    String t=tenant.toString();
    var platform=new Context(null,admin.toString(),UUID.randomUUID().toString());
    for(String type:List.of("Warehouse","StorageArea","StorageLocation","CountryRegion","Subdivision","BusinessPartner")){
      var state=objects.catalog(platform,true).stream().filter(row->
          ((com.appnexus.contracts.businessobject.BusinessObjects.Descriptor)row.get("descriptor")).objectType().equals(type)).findFirst().orElseThrow();
      if(!Boolean.TRUE.equals(state.get("enabled")))objects.activate(platform,type,((Number)state.get("revision")).longValue(),true);
      objects.grant(platform,type,t,true);
    }
    String area="""
        {"revision":-1,"enabled":true,"target":"StorageArea","sourceVersion":9,"targetVersion":2,
         "mapping":{"code":"code","name":"name","parentCode":"code","capacity":"capacity","remarks":"code"},
         "codeSuffix":"-A","nameSuffix":"库区"}
        """;
    String location=area.replace("StorageArea","StorageLocation").replace("Version\":9","Version\":2")
        .replace("-A","-L").replace("库区","库位");
    mvc.perform(get(url("Warehouse")).cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.targets[0].type").value("StorageArea"));
    mvc.perform(put(url("Warehouse")).cookie(owner).contentType("application/json").content(area))
        .andExpect(status().isForbidden());
    publish(foreign,"Warehouse",area,403);
    publish(limited,"Warehouse",area,403);
    publish(owner,"Warehouse",area.replace("StorageArea","Warehouse"),400);
    publish(owner,"Warehouse",area.replace("StorageArea","Account"),400);
    publish(owner,"Warehouse",area.replace("Version\":9","Version\":8"),409);
    publish(owner,"Warehouse",area.replace("remarks","tenantId"),400);
    publish(owner,"Warehouse",area.replace("remarks\":\"code","remarks\":\"phone"),400);
    publish(owner,"Warehouse",area.replace("capacity\":\"capacity","capacity\":\"name"),400);
    publish(owner,"Warehouse",area.replace("parentCode\":\"code\",",""),400);
    // 先写入有效创建规则，再故意制造后续触发器版本冲突。随后首次发布仍须接受 -1。
    String batch="/api/business-objects/Warehouse/release";
    String conflict="""
        {"revision":-1,"creation":%s,"operations":[{"trigger":"update","revision":77,"enabled":true,"sourceVersion":9,"branches":[]}]}
        """.formatted(area);
    mvc.perform(put(batch).cookie(owner).contentType("application/json").content(conflict)).andExpect(status().isForbidden());
    for(var denied:List.of(limited,foreign))
      mvc.perform(put(batch).cookie(denied).with(csrf()).contentType("application/json").content(conflict)).andExpect(status().isForbidden());
    mvc.perform(put(batch).cookie(owner).with(csrf()).contentType("application/json").content(conflict)).andExpect(status().isConflict());
    mvc.perform(get(url("Warehouse")).cookie(owner)).andExpect(jsonPath("$.history").isEmpty());
    publish(owner,"StorageArea",location,200);
    publish(owner,"Warehouse",area,200);
    publish(owner,"Warehouse",area,409);
    mvc.perform(get(url("Warehouse")).cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.history[0].mapping.remarks").value("code"))
        .andExpect(jsonPath("$.history[0].createdBy").isNotEmpty());
    warehouse(owner,"W4",200);
    assertThat(jdbc.queryForObject("SELECT CONCAT(parent_code,':',name,':',remarks) FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code='W4-A'",String.class,t)).isEqualTo("W4:来源仓库区:W4");
    assertThat(jdbc.queryForObject("SELECT parent_code FROM md_storage_location WHERE tenant_id=UUID_TO_BIN(?) AND code='W4-A-L'",String.class,t)).isEqualTo("W4-A");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_link_run WHERE tenant_id=UUID_TO_BIN(?) AND result_code='CREATE_SUCCESS'",Integer.class,t)).isEqualTo(2);
    warehouse(owner,"W4",409);
    assertThat(count(t,"W4")).isEqualTo(1);
    verifyPartnerChain(owner,t);
    warehouse(foreign,"W4",200);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code='W4-A'",Integer.class,other.toString())).isZero();
    objects.grant(platform,"StorageLocation",t,false);
    warehouse(owner,"NOACCESS",403);
    assertThat(count(t,"NOACCESS")).isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_link_run WHERE tenant_id=UUID_TO_BIN(?) AND result_code='CREATE_ROLLBACK'",
        Integer.class,t)).isEqualTo(2);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code='NOACCESS-A'",Integer.class,t)).isZero();
    objects.grant(platform,"StorageLocation",t,true);
    warehouse(owner,"X".repeat(63),400);
    assertThat(count(t,"X".repeat(63))).isZero();
    publish(owner,"Warehouse","{\"revision\":0,\"enabled\":false}",200);
    warehouse(owner,"STOP",200);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code='STOP-A'",Integer.class,t)).isZero();
    String geo="""
        {"revision":-1,"enabled":true,"target":"Subdivision","sourceVersion":1,"targetVersion":1,
         "mapping":{"code":"code","name":"name","parentCode":"code"},"codeSuffix":"-01","nameSuffix":"下级区划"}
        """;
    publish(owner,"CountryRegion",geo,200);
    mvc.perform(post("/api/master-data/country-region").cookie(owner).with(csrf()).contentType("application/json")
        .content("""
            {"code":"TEST4","name":"测试地区","attributes":{"parentCode":"continent:AS"},"version":0}
            """)).andExpect(status().isOk());
    assertThat(jdbc.queryForObject("SELECT country_code FROM md_subdivision WHERE tenant_id=UUID_TO_BIN(?) AND code='TEST4-01'",String.class,t)).isEqualTo("TEST4");
    verifyBrowser(owner,t);
  }

  /** 客商、仓库、库区、库位使用同一组创建端口，不允许将联系人字段复制到仓库备注。 */
  private void verifyPartnerChain(Cookie owner,String tenant)throws Exception{
    String rule="""
        {"revision":-1,"enabled":true,"sourceVersion":8,"targetVersion":9,"target":"Warehouse",
         "mapping":{"code":"code","name":"name","shortName":"code","remarks":"name"},
         "codeSuffix":"-WH","nameSuffix":"仓"}
        """;
    publish(owner,"BusinessPartner",rule.replace("remarks\":\"name","remarks\":\"phone"),400);
    publish(owner,"BusinessPartner",rule,200);
    String type=UUID.randomUUID().toString(),org=UUID.randomUUID().toString();
    jdbc.update("INSERT INTO tenant_organization_type(tenant_id,id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'AUTO4','自动化组织')",tenant,type);
    jdbc.update("INSERT INTO tenant_organization_unit(tenant_id,id,code,type_id,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'AUTO4',UUID_TO_BIN(?),'编排组织')",tenant,org,type);
    mvc.perform(post("/api/master-data/partner").cookie(owner).with(csrf()).contentType("application/json")
        .content("""
            {"code":"PARTNER4","name":"供应商","organizationId":"%s","attributes":{"partnerType":"CUSTOMER"},"version":0}
            """.formatted(org))).andExpect(status().isOk());
    assertThat(jdbc.queryForObject("SELECT short_name FROM md_warehouse WHERE tenant_id=UUID_TO_BIN(?) AND code='PARTNER4-WH'",String.class,tenant)).isEqualTo("PARTNER4");
    assertThat(jdbc.queryForObject("SELECT parent_code FROM md_storage_location WHERE tenant_id=UUID_TO_BIN(?) AND code='PARTNER4-WH-A-L'",String.class,tenant)).isEqualTo("PARTNER4-WH-A");
  }

  /** 仅测试容器使用一次性会话。浏览器修改并发布字段映射，再由真实 API 新增验证。 */
  private void verifyBrowser(Cookie owner,String tenant)throws Exception{
    String script=System.getProperty("studio.creation.browser");
    if(script==null)return;
    runBrowser(owner,script,"creation");
    warehouse(owner,"WEB4",200);
    new com.appnexus.platform.security.AuthorityEventWorker(events,scheduled,true,consumers).processFirst();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code IN ('WEB4-WEB1','WEB4-WEB2')",Integer.class,tenant)).isEqualTo(2);
    assertThat(jdbc.queryForObject("SELECT remarks FROM md_storage_area WHERE tenant_id=UUID_TO_BIN(?) AND code='WEB4-UI'",String.class,tenant))
        .isEqualTo("来源仓");
    runBrowser(owner,script,"trace");
  }

  /** 通过临时会话分别验收发布和只读链路回查。 */
  private void runBrowser(Cookie owner,String script,String mode)throws Exception{
    var log=java.nio.file.Files.createTempFile("creation-browser-",".log");
    var browser=new ProcessBuilder("python",script,mode).redirectErrorStream(true).redirectOutput(log.toFile()).start();
    try{
      try(var input=new java.io.PrintWriter(browser.getOutputStream(),false,java.nio.charset.StandardCharsets.UTF_8)){
        input.println(port);input.println("");input.println("");input.println(owner.getValue());
      }
      assertThat(browser.waitFor(150,java.util.concurrent.TimeUnit.SECONDS)).as("浏览器检查 %s",log).isTrue();
      assertThat(browser.exitValue()).as("浏览器检查 %s",log).isZero();
    }finally{
      if(browser.isAlive())browser.destroyForcibly();
    }
  }
}
