package com.appnexus.platform;

import com.appnexus.contracts.businessobject.BusinessObjects.Provider;
import com.appnexus.platform.persistence.organization.OrganizationAdministratorBootstrap;
import jakarta.servlet.http.Cookie;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 在真实租户、迁移后数据库和组织权限链上分别核对组织主档、关系与任职字段。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class OrganizationFieldModelIntegrationTest extends DatabaseTestSupport {
    private static final String ROOT="/api/organization/domain/";
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired List<Provider> providers;
    @Autowired OrganizationAdministratorBootstrap bootstrap;
    private Cookie cookie;

    @Test void fourOrganizationObjectsEnforceFieldModels() throws Exception {
        var tenant=UUID.randomUUID().toString();
        var account=UUID.randomUUID().toString();
        var member=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO platform_tenant(id,name) VALUES(UUID_TO_BIN(?),'组织字段测试')",tenant);
        jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,'字段测试','unused')",account,"org-"+account);
        jdbc.update("INSERT INTO tenant_member(id,tenant_id,account_id) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?))",member,tenant,account);
        bootstrap.initialize(UUID.fromString(tenant),UUID.fromString(member));
        cookie=mvc.perform(post("/bff/tenants/current").with(authenticated(account,0)).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("tenantId",tenant))))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("JSESSIONID");
        var owners=Map.of("OrganizationType","tenant_organization_type","OrganizationRelation","tenant_organization_relation",
                "Position","tenant_organization_position","PositionAssignment","tenant_person_position");
        for(var object:owners.entrySet()) {
            var provider=providers.stream().filter(p->p.descriptor().objectType().equals(object.getKey())).findFirst().orElseThrow();
            var model=provider.fieldModel().orElseThrow();
            assertThat(model.operations().keySet()).containsExactlyInAnyOrderElementsOf(provider.descriptor().operations().stream().map(op->op.operationCode()).toList());
            String table=object.getValue();
            var columns=jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table);
            assertThat(columns).isNotEmpty();
            assertThat(model.fields().values().stream().map(f->f.source()).filter(s->s.startsWith(table+"."))
                    .map(s->s.substring(table.length()+1,s.indexOf('，'))).collect(java.util.stream.Collectors.toSet())).containsExactlyInAnyOrderElementsOf(columns);
        }
        var organization=providers.stream().filter(provider->provider.descriptor().objectType().equals("OrganizationUnit")).findFirst().orElseThrow();
        var orgModel=organization.fieldModel().orElseThrow();
        assertThat(orgModel.operations().keySet()).containsExactlyInAnyOrderElementsOf(organization.descriptor().operations().stream().map(op->op.operationCode()).toList());
        for(String table:List.of("tenant_organization_unit","tenant_person_leader")){
            var columns=orgModel.fields().values().stream().map(f->f.source()).filter(source->source.startsWith(table+".")&&source.contains("，"))
                    .map(source->source.substring(table.length()+1,source.indexOf('，'))).collect(java.util.stream.Collectors.toSet());
            assertThat(columns).containsExactlyInAnyOrderElementsOf(jdbc.queryForList(
                    "SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table));
        }
        mvc.perform(post("/api/organization/units").cookie(cookie).with(csrf()).contentType("application/json")
                .content("{\"name\":\"不得新增\",\"enabled\":true}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_organization_unit WHERE tenant_id=UUID_TO_BIN(?) AND name='不得新增'",Integer.class,tenant)).isZero();
        legalEntityCurrencyUsesDeclaredFields(tenant);
        String type=create("types",Map.of("code","FIXTURE","name","组织类型"));
        change("types",type,Map.of("name","组织类型二","enabled",true,"version",0));
        String first=unit("ORG1",type),second=unit("ORG2",type);
        String relation=create("relations",Map.of("relationType","DEPENDENCY","sourceId",first,"targetId",second));
        mvc.perform(delete(ROOT+"relations/"+relation).cookie(cookie).with(csrf()).param("version","0").param("tenantId",tenant))
                .andExpect(status().isBadRequest());
        mvc.perform(delete(ROOT+"relations/"+relation).cookie(cookie).with(csrf()).param("version","0")).andExpect(status().isOk());
        String position=create("positions",Map.of("organizationId",first,"code","POSITION","name","岗位"));
        change("positions",position,Map.of("name","岗位二","enabled",true,"version",0));
        String person=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO md_person(id,tenant_id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'P1','人员')",person,tenant);
        String assignment=create("assignments",Map.of("personId",person,"positionId",position,"startsAt","2026-01-01T00:00:00Z"));
        change("assignments",assignment,Map.of("endsAt","2027-01-01T00:00:00Z","enabled",true,"version",0));
    }

    /** 通过真实租户端点验证法人本币可读写，并拒绝客户端自报租户。 */
    private void legalEntityCurrencyUsesDeclaredFields(String tenant) throws Exception {
        var legalTypes=jdbc.queryForList("SELECT BIN_TO_UUID(id) FROM tenant_organization_type WHERE tenant_id=UUID_TO_BIN(?) AND code='LEGAL_ENTITY'",String.class,tenant);
        String type=legalTypes.isEmpty()?create("types",Map.of("code","LEGAL_ENTITY","name","法人组织")):legalTypes.getFirst();
        var response=mvc.perform(post(ROOT+"units").cookie(cookie).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("typeId",type,"code","LEGAL_TEST","name","法人组织测试","localCurrency","CNY"))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.localCurrency").value("CNY"))
                .andExpect(jsonPath("$.tenantId").doesNotExist()).andReturn().getResponse();
        String id=json.readTree(response.getContentAsString()).get("id").asString();
        String query="SELECT local_currency FROM tenant_organization_unit WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)";
        var changes=Map.of("name","法人组织测试","enabled",true,"version",0,"localCurrency","EUR");
        var disallowed=new HashMap<>(changes);
        disallowed.put("tenantId",UUID.randomUUID().toString());
        mvc.perform(put(ROOT+"units/"+id).cookie(cookie).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(disallowed))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject(query,String.class,tenant,id)).isEqualTo("CNY");
        mvc.perform(put(ROOT+"units/"+id).cookie(cookie).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(changes))).andExpect(status().isOk())
                .andExpect(jsonPath("$.localCurrency").value("EUR"));
        mvc.perform(get(ROOT+"units").cookie(cookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.code == 'LEGAL_TEST')].localCurrency",org.hamcrest.Matchers.contains("EUR")));
        assertThat(jdbc.queryForObject(query,String.class,tenant,id)).isEqualTo("EUR");
    }

    private String unit(String code,String type) throws Exception {
        var response=mvc.perform(post(ROOT+"units").cookie(cookie).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("typeId",type,"code",code,"name",code))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asString();
    }

    private String create(String path,Map<String,Object> body) throws Exception {
        var invalid=new HashMap<>(body);
        invalid.put("tenantId",UUID.randomUUID().toString());
        mvc.perform(post(ROOT+path).cookie(cookie).with(csrf()).contentType("application/json").content(json.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest());
        var response=mvc.perform(post(ROOT+path).cookie(cookie).with(csrf()).contentType("application/json").content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.version").value(0)).andExpect(jsonPath("$.tenantId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(get(ROOT+path).cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").exists())
                .andExpect(jsonPath("$[0].tenantId").doesNotExist());
        return json.readTree(response).get("id").asString();
    }

    private void change(String path,String id,Map<String,Object> body) throws Exception {
        var invalid=new HashMap<>(body);
        invalid.put("createdBy",UUID.randomUUID().toString());
        mvc.perform(put(ROOT+path+"/"+id).cookie(cookie).with(csrf()).contentType("application/json").content(json.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest());
        mvc.perform(put(ROOT+path+"/"+id).cookie(cookie).with(csrf()).contentType("application/json").content(json.writeValueAsString(body)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.createdBy").doesNotExist());
    }
}
