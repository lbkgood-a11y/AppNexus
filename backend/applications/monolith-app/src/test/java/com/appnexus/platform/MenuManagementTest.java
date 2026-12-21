package com.appnexus.platform;
import com.appnexus.platform.security.operation.OperationRegistry;

import com.appnexus.platform.configuration.MenuManagement;
import com.appnexus.platform.configuration.NavigationQuery;
import com.appnexus.platform.persistence.platformscope.MyBatisMenuManagement;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import java.util.ConcurrentModificationException;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 使用真实 MySQL 验证菜单层级、乐观锁、平台授权、CSRF 与审计事务。 */
@SpringBootTest(properties="app.public-url=http://localhost:18080")
@ActiveProfiles("local")
@AutoConfigureMockMvc
class MenuManagementTest extends DatabaseTestSupport {
 @Autowired OperationRegistry operationRegistry;
 @Autowired MyBatisMenuManagement menus;
 @Autowired MyBatisPlatformAdministration administration;
 @Autowired org.springframework.security.crypto.password.PasswordEncoder encoder;
 @Autowired JdbcTemplate jdbc;
 @Autowired MockMvc mvc;
 @Autowired NavigationQuery navigation;
 @Autowired com.appnexus.platform.configuration.BusinessValueCatalog businessValues;
 UUID actor;
 /** 通过真实 MVC 转换器验证审计投影，避免仅直接调用 Advice 漏掉泛型集合序列化故障。 */
 @Test void menuListSerializesAuditProjection() throws Exception {
  var result=mvc.perform(get("/bff/platform/menus").with(authenticated(actor.toString(),0))).andReturn();
  assertThat(result.getResolvedException()).isNull();
  assertThat(result.getResponse().getStatus()).isEqualTo(200);
  var rows=tools.jackson.databind.json.JsonMapper.builder().build().readTree(result.getResponse().getContentAsString());
  assertThat(rows.isArray()).isTrue();
  assertThat(rows.size()).isGreaterThan(0);
  assertThat(rows.get(0).has("audit")).isTrue();
 }
 @BeforeEach void initialize(){actor=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",String.class));administration.initializeAdministrator("admin-test");}
 /** 共享字典使用真实平台授权，未认证调用不能读取目录。 */
 @Test void platformDictionaryReadsSeededCatalogThroughUnifiedAuthorization() throws Exception {
  String path="/bff/platform/dictionaries";
  assertThat(navigation.current(actor,null,null,0).items()).extracting(MenuManagement.Menu::component)
      .contains("platform/dictionaries");
  String dictionary=jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM platform_dictionary WHERE code='partner_nature'",String.class);
  mvc.perform(get(path)).andExpect(status().isUnauthorized());
  mvc.perform(get(path).with(authenticated(actor.toString(),0)))
   .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.code == 'partner_nature')].id").value(dictionary));
  mvc.perform(get(path+"/"+dictionary+"/items").with(authenticated(actor.toString(),0)))
   .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.code == 'private')].value").value("PRIVATE"));
 }

 /** 平台改名与租户继承值同事务，租户覆盖仍由租户独立维护。 */
 @Test void platformDictionaryRenamePreservesTenantOverrideAndRejectsStaleVersion() throws Exception {
  String dictionary=jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM platform_dictionary WHERE code='partner_nature'",String.class);
  String item=jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM platform_dictionary_item WHERE dictionary_id=UUID_TO_BIN(?) AND code='private'",String.class,dictionary);
  String inherited=UUID.randomUUID().toString(), overridden=UUID.randomUUID().toString();
  for(String tenant:java.util.List.of(inherited,overridden)){
   String tenantDictionary=UUID.randomUUID().toString();
   String override=tenant.equals(overridden) ? "租户覆盖名称" : null;
   jdbc.update("INSERT INTO platform_tenant(id,name) VALUES(UUID_TO_BIN(?),?)",tenant,"字典改名样本"+tenant);
   jdbc.update("INSERT INTO tenant_dictionary(id,tenant_id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'partner_nature','客商性质')",
       tenantDictionary,tenant);
   jdbc.update("""
       INSERT INTO tenant_dictionary_item(id,tenant_id,dictionary_id,platform_item_id,platform_name_override,code,item_value,name)
       VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),?,'private','PRIVATE',?)
       """,UUID.randomUUID().toString(),tenant,tenantDictionary,item,override,override==null?"民营":override);
  }
  String path="/bff/platform/dictionaries/"+dictionary+"/items/"+item+"/name";
  String change=tools.jackson.databind.json.JsonMapper.builder().build()
      .writeValueAsString(java.util.Map.of("name","平台更新名称","version",0));
  mvc.perform(put(path).with(authenticated(actor.toString(),0)).contentType("application/json").content(change))
     .andExpect(status().isForbidden());
  mvc.perform(put(path).with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json").content(change))
     .andExpect(status().isNoContent());
  mvc.perform(put(path).with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json").content(change))
     .andExpect(status().isConflict());
  assertThat(jdbc.queryForObject("SELECT name FROM tenant_dictionary_item WHERE platform_item_id=UUID_TO_BIN(?) AND tenant_id=UUID_TO_BIN(?)",
      String.class,item,inherited)).isEqualTo("平台更新名称");
  assertThat(jdbc.queryForObject("SELECT name FROM tenant_dictionary_item WHERE platform_item_id=UUID_TO_BIN(?) AND tenant_id=UUID_TO_BIN(?)",
      String.class,item,overridden)).isEqualTo("租户覆盖名称");
  assertThat(jdbc.queryForObject("SELECT item_value FROM platform_dictionary_item WHERE id=UUID_TO_BIN(?)",String.class,item))
      .isEqualTo("PRIVATE");
 }

 /** 平台新增经过真实 API，已有与新开通租户均获得可引用的共享项。 */
 @Test void createsSharedDictionariesAndItemsForExistingAndNewTenants() throws Exception {
  var platformModel=new com.appnexus.platform.managementapi.configuration.PlatformDictionaryDeclaration().fieldModel().orElseThrow();
  var tenantModel=new com.appnexus.platform.appapi.configuration.BusinessDictionaryDeclaration().fieldModel().orElseThrow();
  for(var table:java.util.List.of("platform_dictionary","platform_dictionary_item","platform_dictionary_status_history",
          "tenant_dictionary","tenant_dictionary_item","tenant_dictionary_audit","tenant_dictionary_item_reference")){
    var fields=table.startsWith("platform")?platformModel.fields():tenantModel.fields();
    var columns=fields.values().stream().map(field->field.source()).filter(source->source.startsWith(table+".")&&source.contains("，"))
            .map(source->source.substring(table.length()+1,source.indexOf('，'))).collect(java.util.stream.Collectors.toSet());
    assertThat(columns).containsExactlyInAnyOrderElementsOf(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table));
  }
  var json=tools.jackson.databind.json.JsonMapper.builder().build();
  UUID existing=UUID.randomUUID();
  jdbc.update("INSERT INTO platform_tenant(id,name) VALUES(UUID_TO_BIN(?),'共享字典既有租户')",existing.toString());
  String base="/bff/platform/dictionaries";
  mvc.perform(post(base).with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json")
          .content("{\"code\":\"illegal_field_test\",\"name\":\"非法字段\",\"createdBy\":\"x\"}")).andExpect(status().isBadRequest());
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_dictionary WHERE code='illegal_field_test'",Integer.class)).isZero();
  String payload=json.writeValueAsString(java.util.Map.of("code","shared_delivery_test","name","共享交付测试","sortOrder",20));
  var response=mvc.perform(post(base).with(authenticated(actor.toString(),0)).with(csrf())
      .contentType("application/json").content(payload)).andExpect(status().isOk()).andReturn().getResponse();
  String dictionary=json.readTree(response.getContentAsString()).path("id").asText();
  // 模拟迁移前没有对应容器的旧租户；新项发布应在原事务补齐缺失容器。
  assertThat(jdbc.update("DELETE FROM tenant_dictionary WHERE tenant_id=UUID_TO_BIN(?) AND code='shared_delivery_test'",
      existing.toString())).isEqualTo(1);
  String items=base+"/"+dictionary+"/items";
  String createItem=json.writeValueAsString(java.util.Map.of("code","standard","value","001","name","标准交付","sortOrder",20));
  var created=mvc.perform(post(items).with(authenticated(actor.toString(),0)).with(csrf())
      .contentType("application/json").content(createItem)).andExpect(status().isOk()).andReturn().getResponse();
  String item=json.readTree(created.getContentAsString()).path("id").asText();
  UUID newcomer=administration.createTenant(actor,UUID.randomUUID(),"共享字典后开通租户",actor).id();
  for(UUID tenant:java.util.List.of(existing,newcomer)){
   var row=jdbc.queryForMap("""
       SELECT BIN_TO_UUID(i.platform_item_id) platform_item, i.item_value
       FROM tenant_dictionary d JOIN tenant_dictionary_item i ON i.dictionary_id=d.id AND i.tenant_id=d.tenant_id
       WHERE d.tenant_id=UUID_TO_BIN(?) AND d.code='shared_delivery_test' AND i.code='standard'
       """,tenant.toString());
   assertThat(row).containsEntry("platform_item",item).containsEntry("item_value","001");
   assertThat(businessValues.options(tenant,java.util.Map.of("delivery","shared_delivery_test")).get("delivery"))
       .containsExactly(new com.appnexus.platform.configuration.BusinessValueCatalog.Option("001","标准交付",true));
  }
  jdbc.update("""
      INSERT INTO tenant_dictionary_item(id,tenant_id,dictionary_id,code,item_value,name)
      SELECT UUID_TO_BIN(UUID()),tenant_id,id,'local_only','COLLISION','租户自定义'
      FROM tenant_dictionary WHERE tenant_id=UUID_TO_BIN(?) AND code='shared_delivery_test'
      """,existing.toString());
  String collision=json.writeValueAsString(java.util.Map.of("code","base_collision","value","COLLISION","name","冲突","sortOrder",20));
  mvc.perform(post(items).with(authenticated(actor.toString(),0)).with(csrf())
      .contentType("application/json").content(collision)).andExpect(status().isConflict());
  assertThat(jdbc.queryForObject("""
      SELECT COUNT(*) FROM platform_dictionary_item WHERE dictionary_id=UUID_TO_BIN(?) AND code='base_collision'
      """,Integer.class,dictionary)).isZero();
  assertThat(jdbc.queryForObject("""
      SELECT COUNT(*) FROM tenant_dictionary_item WHERE tenant_id=UUID_TO_BIN(?) AND item_value='COLLISION'
      """,Integer.class,existing.toString())).isEqualTo(1);
  String dictionaryStatus=base+"/"+dictionary+"/status", itemStatus=items+"/"+item+"/status";
  var binding=java.util.Map.of("delivery","shared_delivery_test");
  putDictionaryStatus(dictionaryStatus,false,0,204);
  assertThat(businessValues.options(existing,binding).get("delivery"))
      .contains(new com.appnexus.platform.configuration.BusinessValueCatalog.Option("001","标准交付",false),
          new com.appnexus.platform.configuration.BusinessValueCatalog.Option("COLLISION","租户自定义",true));
  assertThat(businessValues.names(existing,java.util.List.of(
      new com.appnexus.platform.configuration.BusinessValueCatalog.NameKey("shared_delivery_test","001"))))
      .containsValue("标准交付");
  putDictionaryStatus(dictionaryStatus,false,0,409);
  putDictionaryStatus(dictionaryStatus,true,1,204);
  putDictionaryStatus(itemStatus,false,0,204);
  assertThat(businessValues.options(newcomer,binding).get("delivery"))
      .containsExactly(new com.appnexus.platform.configuration.BusinessValueCatalog.Option("001","标准交付",false));
  String history=base+"/"+dictionary+"/status-history";
  mvc.perform(get(history).with(authenticated(actor.toString(),0)).param("size","1"))
      .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
      .andExpect(jsonPath("$.items[0].after").value("ENABLED"));
  mvc.perform(get(history).with(authenticated(actor.toString(),0)).param("itemId",item))
      .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
      .andExpect(jsonPath("$.items[0].after").value("DISABLED"))
      .andExpect(jsonPath("$.items[0].actor").value(actor.toString()));
  String child=createPlatformChild(items,item,"priority","PRIORITY");
  String grandchild=createPlatformChild(items,child,"priority_express","PRIORITY_EXPRESS");
  UUID later=administration.createTenant(actor,UUID.randomUUID(),"共享层级后开通租户",actor).id();
  for(UUID tenant:java.util.List.of(existing,newcomer,later)){
   assertThat(jdbc.queryForObject("""
       SELECT BIN_TO_UUID(parent.platform_item_id)
       FROM tenant_dictionary_item child JOIN tenant_dictionary_item parent
         ON parent.id=child.parent_id AND parent.tenant_id=child.tenant_id AND parent.dictionary_id=child.dictionary_id
       WHERE child.tenant_id=UUID_TO_BIN(?) AND child.platform_item_id=UUID_TO_BIN(?)
       """,String.class,tenant.toString(),grandchild)).isEqualTo(child);
  }
  String foreign=jdbc.queryForObject("""
      SELECT BIN_TO_UUID(i.id) FROM platform_dictionary_item i JOIN platform_dictionary d ON d.id=i.dictionary_id
      WHERE d.code='partner_nature' AND i.code='private'
      """,String.class);
  String invalid=json.writeValueAsString(java.util.Map.of("parentId",foreign,"code","other_parent",
      "value","OTHER_PARENT","name","无效上级","sortOrder",20));
  mvc.perform(post(items).with(authenticated(actor.toString(),0)).with(csrf())
      .contentType("application/json").content(invalid)).andExpect(status().isConflict());
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_dictionary_item WHERE code='other_parent'",Integer.class)).isZero();

 }

 /** 以真实平台会话新增子项并取得平台标识，用于验证租户本地外键。 */
 private String createPlatformChild(String path,String parent,String code,String value) throws Exception {
  var json=tools.jackson.databind.json.JsonMapper.builder().build();
  String payload=json.writeValueAsString(java.util.Map.of("parentId",parent,"code",code,"value",value,
      "name","共享子项","sortOrder",20));
  var response=mvc.perform(post(path).with(authenticated(actor.toString(),0)).with(csrf())
      .contentType("application/json").content(payload)).andExpect(status().isOk()).andReturn().getResponse();
  var item=json.readTree(response.getContentAsString());
  assertThat(item.path("parentId").asText()).isEqualTo(parent);
  return item.path("id").asText();
 }

 /** 使用真实 CSRF 会话提交当前版本，成功和冲突由统一字典契约返回。 */
 private void putDictionaryStatus(String path,boolean enabled,long version,int expected) throws Exception {
  String payload=tools.jackson.databind.json.JsonMapper.builder().build()
      .writeValueAsString(java.util.Map.of("enabled",enabled,"version",version));
  mvc.perform(put(path).with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json").content(payload))
      .andExpect(status().is(expected));
 }

 private MenuManagement.Command command(UUID parent,MenuManagement.Type type,String code){return new MenuManagement.Command(parent,type,code,"菜单","Menu",null,null,"ri/menu-line",null,10,true,true,MenuManagement.Scope.PLATFORM,type==MenuManagement.Type.EXTERNAL?"https://example.com/track":null);}


 /** 功能清单向已授权平台主体返回代码快照，未登录请求不得读取。 */
 /** 租户维护与字典查询投影保持同一字段目录和实际成员授权。 */
 @Test void tenantDictionaryFieldsAreEnforcedOnManagementAndLookup() throws Exception {
  var member=UUID.randomUUID();
  administration.createUser(actor,member,"dictionary-"+member,"字典管理员",encoder.encode("isolated-test-password"));
  var tenant=administration.createTenant(actor,UUID.randomUUID(),"字典字段验证",member).id();
  var cookie=mvc.perform(post("/bff/tenants/current").with(authenticated(member.toString(),0)).with(csrf())
          .contentType("application/json").content("{\"tenantId\":\""+tenant+"\"}")).andExpect(status().isOk())
          .andReturn().getResponse().getCookie("JSESSIONID");
  String path="/api/configuration/dictionaries";
  var json=tools.jackson.databind.json.JsonMapper.builder().build();
  String payload="{\"code\":\"field_check\",\"name\":\"字段验证\",\"description\":\"测试\",\"sortOrder\":0}";
  var result=mvc.perform(post(path).cookie(cookie).with(csrf()).contentType("application/json").content(payload))
          .andExpect(status().isOk()).andExpect(jsonPath("$.tenantId").doesNotExist()).andReturn().getResponse();
  String id=json.readTree(result.getContentAsString()).get("id").asString(),items=path+"/"+id+"/items";
  String item="{\"code\":\"one\",\"value\":\"A\",\"name\":\"甲\",\"description\":\"测试\",\"sortOrder\":0}";
  mvc.perform(post(items).cookie(cookie).with(csrf()).contentType("application/json")
          .content(item.replace("\"value\":","\"platformItemId\":\"untrusted\",\"value\":"))).andExpect(status().isBadRequest());
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_dictionary_item WHERE dictionary_id=UUID_TO_BIN(?)",Integer.class,id)).isZero();
  mvc.perform(post(items).cookie(cookie).with(csrf()).contentType("application/json").content(item))
          .andExpect(status().isOk()).andExpect(jsonPath("$.value").value("A")).andExpect(jsonPath("$.deletedBy").doesNotExist());
  mvc.perform(get(path+"/lookup/field_check").cookie(cookie)).andExpect(status().isOk())
          .andExpect(jsonPath("$[0].value").value("A")).andExpect(jsonPath("$[0].platformItemId").doesNotExist());
 }
 @Test void featureCatalogUsesRegisteredOperationsAndRejectsUnauthenticatedReaders() throws Exception {
  var model=new com.appnexus.platform.managementapi.configuration.NavigationMenuDeclaration().fieldModel().orElseThrow();
  for(String table:java.util.List.of("platform_menu","platform_menu_resource","platform_menu_audit")){
    var columns=model.fields().values().stream().map(field->field.source()).filter(source->source.startsWith(table+"."))
            .map(source->source.substring(table.length()+1,source.indexOf('，'))).collect(java.util.stream.Collectors.toSet());
    assertThat(columns).containsExactlyInAnyOrderElementsOf(jdbc.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table));
  }
  int beforeMenuCount=jdbc.queryForObject("SELECT COUNT(*) FROM platform_menu",Integer.class);
  mvc.perform(post("/bff/platform/menus").with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json")
          .content("{\"code\":\"FIELD-INVALID\",\"enabled\":true,\"createdBy\":\"invalid\"}")).andExpect(status().isBadRequest());
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_menu",Integer.class)).isEqualTo(beforeMenuCount);
  mvc.perform(get("/bff/navigation").with(authenticated(actor.toString(),0))).andExpect(status().isOk())
          .andExpect(jsonPath("$.items").isArray()).andExpect(jsonPath("$.contextVersion").isNumber());
  mvc.perform(get("/bff/platform/menus/features")).andExpect(status().isUnauthorized());
  mvc.perform(get("/bff/platform/operation-catalog")).andExpect(status().isUnauthorized());
  mvc.perform(get("/bff/platform/object-catalog")).andExpect(status().isUnauthorized());
  mvc.perform(get("/bff/platform/object-catalog").with(authenticated(actor.toString(),0))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
   .andExpect(jsonPath("$[?(@.code == 'OrganizationUnit')].category").value("MASTER_DATA"))
   // 组织已由唯一 Provider 提供真实操作和入口管控，属于可配置对象；不表示已接入审批或打印。
   .andExpect(jsonPath("$[?(@.code == 'OrganizationUnit')].configurable").value(true))
   .andExpect(jsonPath("$[?(@.code == 'OrganizationUnit')].operations[?(@.id == 'OrganizationUnit.create')].permissions").isNotEmpty());
  mvc.perform(get("/bff/platform/users/"+actor+"/operation-diagnostics")).andExpect(status().isUnauthorized());
  mvc.perform(get("/bff/platform/users/"+actor+"/operation-diagnostics").with(authenticated(actor.toString(),0))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$[?(@.operation.id == 'Account.update')].data[0].resource").value("identity.account"));
  mvc.perform(get("/bff/platform/operation-catalog").with(authenticated(actor.toString(),0))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
  mvc.perform(get("/bff/platform/menus/features").with(authenticated(actor.toString(),0)))
    .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
    .andExpect(jsonPath("$[?(@.page.key == 'platform/features')].operations[0]").value("configuration.menu:read"))
    .andExpect(jsonPath("$[?(@.page.key == 'account/profile')].page.path").value("/account/profile"));
  mvc.perform(get("/bff/platform/menus/pages").with(authenticated(actor.toString(),0)))
    .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.key == 'account/profile')]").isEmpty());
 }

 /** 隐藏不取消合法路由，停用才阻断；诊断与真实导航必须得出一致结果。 */
 @Test void pageDiagnosticsSeparateVisibilityFromRuntimeAccess(){
  String key="platform/features";
  try{
   jdbc.update("UPDATE platform_menu SET visible=FALSE WHERE component_key=?",key);
   var hidden=navigation.inspect(actor,null,null).stream().filter(page->page.page().equals(key)).findFirst().orElseThrow();
   assertThat(hidden.accessible()).isTrue();assertThat(hidden.visible()).isFalse();assertThat(hidden.reasons()).contains("MENU_OR_ANCESTOR_HIDDEN");
   assertThat(navigation.current(actor,null,null,0).items()).extracting(MenuManagement.Menu::component).contains(key);
   jdbc.update("UPDATE platform_menu SET enabled=FALSE WHERE component_key=?",key);
   var disabled=navigation.inspect(actor,null,null).stream().filter(page->page.page().equals(key)).findFirst().orElseThrow();
   assertThat(disabled.accessible()).isFalse();assertThat(disabled.reasons()).contains("MENU_DISABLED");
   assertThat(navigation.current(actor,null,null,0).items()).extracting(MenuManagement.Menu::component).doesNotContain(key);
  }finally{jdbc.update("UPDATE platform_menu SET enabled=TRUE,visible=TRUE WHERE component_key=?",key);}
 }

 @Test void managesTreeWithOptimisticVersionAndAudit(){
  var root=menus.create(actor,command(null,MenuManagement.Type.DIRECTORY,"system"));
  var child=menus.create(actor,command(root.id(),MenuManagement.Type.EXTERNAL,"system.menu"));
  assertThat(menus.list(actor)).extracting(MenuManagement.Menu::id).contains(root.id(),child.id());
  assertThatThrownBy(()->menus.update(actor,root.id(),root.version(),command(child.id(),MenuManagement.Type.DIRECTORY,"system"))).isInstanceOf(IllegalArgumentException.class);
  var updated=menus.update(actor,child.id(),child.version(),command(root.id(),MenuManagement.Type.EXTERNAL,"system.menu"));
  assertThat(updated.version()).isEqualTo(1);
  assertThatThrownBy(()->menus.delete(actor,child.id(),0)).isInstanceOf(ConcurrentModificationException.class);
  menus.delete(actor,child.id(),updated.version());menus.delete(actor,root.id(),root.version());
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_menu_audit WHERE menu_id=UUID_TO_BIN(?)",Integer.class,child.id().toString())).isEqualTo(3);
 }
 @Test void ordinaryAccountIsDeniedAndWritesRequireCsrf() throws Exception {
  UUID ordinary=UUID.randomUUID();
  jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,?,?)",ordinary.toString(),"menu-ordinary","Menu Ordinary","$argon2id$v=19$m=19456,t=2,p=1$AAAAAAAAAAAAAAAAAAAAAA$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
  assertThatThrownBy(()->menus.list(ordinary)).isInstanceOf(SecurityException.class);
  mvc.perform(get("/bff/platform/menus").with(authenticated(ordinary.toString(),0))).andExpect(status().isForbidden());
  mvc.perform(get("/bff/platform/dictionaries").with(authenticated(ordinary.toString(),0))).andExpect(status().isForbidden());
  mvc.perform(post("/bff/platform/menus").with(authenticated(actor.toString(),0)).contentType("application/json").content("{}" )).andExpect(status().isForbidden());
  mvc.perform(post("/bff/platform/menus").with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json").content("{}" )).andExpect(status().isBadRequest());
 }

 /** 外链只允许受控浏览器跳转，危险协议、凭据、反斜杠及伪造组件均拒绝。 */
 @Test void rejectsUnsafeExternalAddressesAndUnregisteredPages(){
  for(String address:java.util.List.of("javascript:alert(1)","//example.com","https://user:password@example.com","https://example.com\\evil","https://example.com\n")) {
   assertThatThrownBy(()->menus.create(actor,external(null,"unsafe"+UUID.randomUUID(),address,MenuManagement.Scope.AUTHENTICATED,1,true)))
    .isInstanceOf(IllegalArgumentException.class);
  }
  assertThatThrownBy(()->menus.create(actor,new MenuManagement.Command(null,MenuManagement.Type.MENU,"unknown.page","页面","Page","/anything","anything",null,null,0,true,true)))
   .isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->menus.create(actor,new MenuManagement.Command(null,MenuManagement.Type.MENU,"changed.permission","页面","Page","/platform/users","platform/users",null,null,0,true,true)))
   .isInstanceOf(IllegalArgumentException.class);
 }

 /** 同值排序按 code 稳定，隐藏页面仍可注册；停用祖先会同时取消其后代访问资格。 */
 @Test void navigationFiltersAncestorsAndUsesStableOrder(){
  var root=menus.create(actor,command(null,MenuManagement.Type.DIRECTORY,"navigation-test"));
  var last=menus.create(actor,external(root.id(),"navigation-test.z","https://example.com/z",MenuManagement.Scope.PLATFORM,7,true));
  var first=menus.create(actor,external(root.id(),"navigation-test.a","https://example.com/a",MenuManagement.Scope.PLATFORM,7,false));
  var entries=navigation.current(actor,null,null,0).items().stream().filter(item->root.id().equals(item.parentId())).toList();
  assertThat(entries).extracting(MenuManagement.Menu::id).containsExactly(first.id(),last.id());
  assertThat(entries.getFirst().visible()).isFalse();
  menus.update(actor,root.id(),root.version(),new MenuManagement.Command(null,MenuManagement.Type.DIRECTORY,root.code(),"菜单","Menu",null,null,null,null,10,true,false));
  assertThat(navigation.current(actor,null,null,0).items()).extracting(MenuManagement.Menu::id).doesNotContain(root.id(),first.id(),last.id());
 }

 /** 普通账号仅获登录公共外链，不泄露平台目录；本人导航无需菜单管理权限。 */
 @Test void currentNavigationIsPersonalAndDoesNotRequireMenuAdministration() throws Exception {
  UUID ordinary=UUID.randomUUID();
  jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,?,?)",ordinary.toString(),"navigation-"+ordinary,"Navigation","not-a-login-password");
  var link=menus.create(actor,external(null,"public-"+ordinary,"https://example.com/help",MenuManagement.Scope.AUTHENTICATED,4,true));
  assertThat(navigation.current(ordinary,null,null,0).items()).extracting(MenuManagement.Menu::id).containsExactly(link.id());
  mvc.perform(get("/bff/navigation").with(authenticated(ordinary.toString(),0))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
  mvc.perform(get("/bff/platform/menus/pages").with(authenticated(ordinary.toString(),0))).andExpect(status().isForbidden());
  mvc.perform(get("/bff/platform/menus/features").with(authenticated(ordinary.toString(),0))).andExpect(status().isForbidden());
  mvc.perform(get("/bff/platform/operation-catalog").with(authenticated(ordinary.toString(),0))).andExpect(status().isForbidden());
  mvc.perform(get("/bff/platform/object-catalog").with(authenticated(ordinary.toString(),0))).andExpect(status().isForbidden());
  mvc.perform(get("/bff/platform/users/"+actor+"/operation-diagnostics").with(authenticated(ordinary.toString(),0))).andExpect(status().isForbidden());
  mvc.perform(get("/bff/platform/authorization-navigation").with(authenticated(ordinary.toString(),0))).andExpect(status().isForbidden());
  mvc.perform(get("/bff/platform/authorization-navigation").with(authenticated(actor.toString(),0))).andExpect(status().isOk());
  mvc.perform(get("/bff/navigation")).andExpect(status().isUnauthorized());
  menus.delete(actor,link.id(),link.version());
 }

 /** 授权视图按域提供完整菜单，不取本人可见菜单；页面资源映射必须明确登记。 */
 @Test void authorizationCatalogPreservesPageResourceRelationships(){
  var platform=navigation.authorizationCatalog(MenuManagement.Scope.PLATFORM);
  assertThat(platform).anySatisfy(item->{assertThat(item.resources()).contains("configuration.menu");assertThat(item.permission()).isEqualTo("configuration.menu:read");});
  assertThat(platform).noneSatisfy(item->assertThat(item.resources()).contains("organization.unit"));
  assertThat(navigation.authorizationCatalog(MenuManagement.Scope.TENANT)).anySatisfy(item->assertThat(item.resources()).contains("organization.unit"));
 }

 /** 平台单据入口属于平台管理目录，修复迁移必须保留受控图标和路由。 */
 @Test void documentRegistryBelongsToPlatformDirectory(){
  var items=navigation.current(actor,null,null,0).items();
  var parent=items.stream().filter(item->item.code().equals("builtin.navigation.platform")).findFirst().orElseThrow();
  var document=items.stream().filter(item->item.component()!=null&&item.component().equals("platform/business-objects")).findFirst().orElseThrow();
  assertThat(document.parentId()).isEqualTo(parent.id());
  assertThat(document.icon()).isEqualTo("ri/file-list-line");
  assertThat(document.path()).isEqualTo("/platform/business-objects");
 }

 /** 租户上下文决定入口域，权限撤销后的下一次快照立即移除组织页面。 */
 @Test void tenantNavigationFollowsRealPermissionDecisions(){
  UUID owner=UUID.randomUUID(),account=UUID.randomUUID();
  for(UUID id:java.util.List.of(owner,account))jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,?,?)",id.toString(),"navigation-"+id,"Navigation","not-a-login-password");
  var tenant=administration.createTenant(actor,UUID.randomUUID(),"Navigation tenant",owner);
  administration.addMember(actor,tenant.id(),account);
  UUID member=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",String.class,tenant.id().toString(),account.toString()));
  UUID ownerMember=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",String.class,tenant.id().toString(),owner.toString()));
  // 验证真实迁移后的三组导航；目录不赋权，无叶子权限的成员也不能看到空分组。
  var ownerItems=navigation.current(owner,tenant.id(),ownerMember,1).items();
  var products=ownerItems.stream().filter(item->item.code().equals("builtin.navigation.masterdata.products")).findFirst().orElseThrow();
  var warehouses=ownerItems.stream().filter(item->item.code().equals("builtin.navigation.masterdata.warehouses")).findFirst().orElseThrow();
  var masterData=ownerItems.stream().filter(item->item.code().equals("builtin.navigation.master-data")).findFirst().orElseThrow();
  var warehousing=ownerItems.stream().filter(item->item.code().equals("builtin.navigation.warehousing")).findFirst().orElseThrow();
  var supplyChain=ownerItems.stream().filter(item->item.code().equals("builtin.navigation.supply-chain")).findFirst().orElseThrow();
  var agreements=ownerItems.stream().filter(item->item.code().equals("builtin.navigation.supply-chain.agreements")).findFirst().orElseThrow();
  assertThat(products.parentId()).isEqualTo(masterData.id());
  assertThat(warehouses.parentId()).isEqualTo(masterData.id());
  assertThat(warehouses.titleZh()).isEqualTo("仓库资料");
  assertThat(supplyChain.parentId()).isNull();
  assertThat(supplyChain.titleZh()).isEqualTo("供应链管理");
  assertThat(agreements.parentId()).isEqualTo(supplyChain.id());
  assertThat(agreements.titleZh()).isEqualTo("协议管理");
  assertThat(agreements.titleEn()).isEqualTo("Agreement management");
  assertThat(ownerItems.stream().filter(item->agreements.id().equals(item.parentId())).map(MenuManagement.Menu::component))
      .containsExactly("supply-chain/purchase-agreements","supply-chain/sales-agreements","supply-chain/tripartite-agreements");
  assertThat(warehousing.parentId()).isNull();
  assertThat(warehousing.titleZh()).isEqualTo("仓储管理");
  assertThat(warehousing.titleEn()).isEqualTo("Warehouse management");
  assertThat(ownerItems.stream().filter(item->products.id().equals(item.parentId())).map(MenuManagement.Menu::component))
    .containsExactly("master-data/product-category","master-data/product","master-data/product-sku","master-data/product-unit","master-data/product-attribute","master-data/product-template");
  assertThat(ownerItems.stream().filter(item->warehouses.id().equals(item.parentId())).map(MenuManagement.Menu::component))
    .containsExactly("master-data/warehouse","master-data/storage");
  assertThat(ownerItems.stream().filter(item->warehousing.id().equals(item.parentId()) && item.component()!=null)
      .map(MenuManagement.Menu::component))
    .containsExactly("warehousing/inventory-overview");
  assertThat(ownerItems).extracting(MenuManagement.Menu::component)
    .doesNotContain("warehousing/personnel-authorization");
  assertWarehouseDocuments(ownerItems,warehousing,"inbound","inbound-notices","inbound-workbench",
      "inbound-quality-orders","inbound-tasks","inbound-metering-orders","inbound-receipt-orders","inbound-templates");
  assertThat(jdbc.queryForList("SELECT code FROM access_permission WHERE code LIKE 'warehousing.%'",String.class))
      .containsExactlyInAnyOrder("warehousing.inbound:issue","warehousing.inbound:update","warehousing.coil.stockbalance:read",
          "warehousing.coil.stockbalance:read_overview","warehousing.inboundtask:read_workbench_queue",
          "warehousing.inboundtask:read_task_list",
          "warehousing.inboundquality:register_sample","warehousing.inboundquality:decide_quality",
          "warehousing.inboundquality:prepare","warehousing.inboundmetering:prepare","warehousing.receipt:prepare",
          "warehousing.inboundmetering:register_external","warehousing.receipt:create_bulk_draft","warehousing.receipt:post",
          "warehousing.receipt:reverse","warehousing.inboundmetering:record_gross",
          "warehousing.inboundmetering:record_tare","warehousing.inboundtask:confirm_unloading",
          "warehousing.inboundquality:inspect_steel","warehousing.inboundmetering:confirm_steel",
          "warehousing.receipt:create_steel_draft","warehousing.inboundtask:read_workbench_detail",
          "warehousing.inboundtask:read_workbench_identity","warehousing.inboundquality:read_workbench_quality",
          "warehousing.inboundmetering:read_workbench_meter","warehousing.receipt:read_workbench_receipt",
          "warehousing.inboundtask:create_from_notice","warehousing.receipt:open_draft",
          "warehousing.inboundtask:raise_site_gate","warehousing.inboundtask:call_site_number","warehousing.inboundtask:print_site_ticket",
          "warehousing.commoditytemplate:list","warehousing.commoditytemplate:save","warehousing.commoditytemplate:publish",
          "warehousing.inboundquality:list_documents","warehousing.inboundquality:read_document",
          "warehousing.inboundmetering:list_documents","warehousing.inboundmetering:read_document",
          "warehousing.receipt:list_documents","warehousing.receipt:read_document");
  assertThat(ownerItems).noneMatch(item->item.component()!=null && item.component().startsWith("warehousing/")
      && !java.util.Set.of("warehousing/inventory-overview","warehousing/inbound-notices","warehousing/inbound-workbench",
          "warehousing/inbound-quality-orders","warehousing/inbound-metering-orders","warehousing/inbound-receipt-orders",
          "warehousing/inbound-templates","warehousing/inbound-tasks").contains(item.component()));
  assertThat(navigation.current(account,tenant.id(),member,1).items()).extracting(MenuManagement.Menu::id)
    .doesNotContain(products.id(),warehouses.id(),warehousing.id(),supplyChain.id(),agreements.id());
  // 待办及本人单据入口可存在；不能把公共导航存在误判为获得组织或配置管理权。
  assertThat(navigation.current(account,tenant.id(),member,1).items()).extracting(MenuManagement.Menu::component)
    .doesNotContain("organization/index","roles/index","business-objects/index","platform/business-objects",
        "warehousing/personnel-authorization");

 }

 /** 核对实际可用的内置单据分组、顺序及构建内页面契约。 */
 private static void assertWarehouseDocuments(java.util.List<MenuManagement.Menu> items,
     MenuManagement.Menu parent,String group,String... documents) {
  var folder=items.stream().filter(item->item.code().equals("builtin.navigation.warehousing."+group))
      .findFirst().orElseThrow();
  assertThat(folder.parentId()).isEqualTo(parent.id());
  assertThat(items.stream().filter(item->folder.id().equals(item.parentId())).map(MenuManagement.Menu::component))
      .containsExactly(java.util.Arrays.stream(documents).map(key->"warehousing/"+key).toArray(String[]::new));
 }

 private MenuManagement.Command external(UUID parent,String code,String address,MenuManagement.Scope scope,int sort,boolean visible){
  return new MenuManagement.Command(parent,MenuManagement.Type.EXTERNAL,code,"外部入口","External entry",null,null,null,null,sort,visible,true,scope,address);
 }
 /** 同一资源不同页面只登记实际操作，菜单未实现的发布/独立启停不再可授予。 */
 @Test void pageOperationsMatchActualActions(){
  var nodes=navigation.authorizationCatalog(MenuManagement.Scope.PLATFORM);
  assertThat(nodes.stream().filter(item->item.titleZh().equals("平台角色")).findFirst().orElseThrow().operations())
   .contains("access.role:create","access.role:delete").doesNotContain("access.role:grant");
  assertThat(nodes.stream().filter(item->item.titleZh().equals("授权中心")).findFirst().orElseThrow().operations())
   .contains("access.role:read","access.role:grant").doesNotContain("access.role:create","access.role:delete","access.role:enable");
  assertThat(nodes.stream().filter(item->item.permission()!=null&&item.permission().equals("configuration.menu:read")).findFirst().orElseThrow().operations())
   .containsExactlyInAnyOrder("configuration.menu:read","configuration.menu:create","configuration.menu:update","configuration.menu:delete");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_permission WHERE enabled=TRUE AND code IN ('configuration.menu:enable','configuration.menu:publish')",Integer.class)).isZero();
  for(var page:com.appnexus.platform.configuration.NavigationPages.all())for(String operation:operationRegistry.permissions(page.key()))
   assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_permission WHERE enabled=TRUE AND code=?",Integer.class,operation)).as(page.key()+" -> "+operation).isEqualTo(1);
 }
}
