package com.appnexus.masterdata.adapter.web.organization;
import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.masterdata.organization.port.OrganizationUnitRepository;

import com.appnexus.platform.authorization.*;
import com.appnexus.masterdata.organization.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** 组织单元入口；过滤器逐请求检查操作权限，仓储强制租户条件，客户端不能指定租户。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.TENANT_BUSINESS)
@RequestMapping("/api/organization")
public class OrganizationController {
    private final OrganizationUnitRepository units;
    private final OrganizationStructure structure;
    private final tools.jackson.databind.json.JsonMapper json;
    public OrganizationController(OrganizationUnitRepository units, OrganizationStructure structure,tools.jackson.databind.json.JsonMapper json) {
        this.units=units;this.structure=structure;this.json=json;
    }
    /** 名称必填，1–100 个 Java UTF-16 字符；不接受客户端指定 ID 或租户。 */
    public record Name(String name) {}

    /** @return 当前租户的组织单元，不返回其他租户的数据 */
 @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.listFlat",reference=true, enforceDeclaredPermission=true)
  @GetMapping("/units")
    ResponseEntity<?> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(OrganizationUnitDeclaration.output("listFlat",units.findAll(),json));
    }
    /** 创建 ID 由服务端生成；重名允许，提交期间客户端须防重复点击。 */
    @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.createFlat",reference=true, enforceDeclaredPermission=true)
  @PostMapping("/units")
    ResponseEntity<?> create(@RequestBody java.util.Map<String,Object> raw) {
        var name=checkedName("createFlat",raw);
        OrganizationUnit unit;
        try{
            unit=OrganizationCommandRuntime.createFlat(structure,name);
        }catch(SecurityException denied){
            throw OrganizationHttpProblems.problem(HttpStatus.FORBIDDEN,"ORGANIZATION_CREATE_SCOPE_REQUIRED","新增根组织需要全部组织范围");
        }
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(OrganizationUnitDeclaration.output("createFlat",unit,json));
    }
    /** 仅重命名当前租户目标；找不到时不暴露其他租户是否存在相同 ID。 */
    @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.rename",reference=true, enforceDeclaredPermission=true)
  @PutMapping("/units/{id}")
    ResponseEntity<Void> rename(@PathVariable UUID id,@RequestBody java.util.Map<String,Object> raw) {
        if (!units.rename(id,checkedName("rename",raw))) throw missing();
        return ResponseEntity.noContent().build();
    }
    /** 删除仅影响当前租户；重复删除返回 404。 */
    @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.delete",reference=true, enforceDeclaredPermission=true)
  @DeleteMapping("/units/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        try { if (!units.delete(id)) throw missing(); }
        catch(IllegalStateException assigned) { throw OrganizationHttpProblems.problem(HttpStatus.CONFLICT,"ORGANIZATION_HAS_MEMBERS","请先解除成员组织归属再删除"); }
        return ResponseEntity.noContent().build();
    }
    /** 与领域名称约束一致，禁止空白或超过 100 字符的名称进入持久层。 */
    private String checkedName(String operation,java.util.Map<String,Object> raw){
        try{return validName(OrganizationUnitDeclaration.bind(operation,raw,Name.class,json));}
        catch(IllegalArgumentException failure){throw OrganizationHttpProblems.problem(HttpStatus.BAD_REQUEST,"INVALID_ORGANIZATION_INPUT","组织字段超出操作声明");}
    }
    private String validName(Name input) {
        if(input.name()==null || input.name().isBlank() || input.name().length()>100)
            throw OrganizationHttpProblems.problem(HttpStatus.BAD_REQUEST,"INVALID_ORGANIZATION_NAME","组织名称须为 1–100 个字符且不能为空白");
        return input.name();
    }
    private org.springframework.web.ErrorResponseException missing() {
        return OrganizationHttpProblems.problem(HttpStatus.NOT_FOUND,"ORGANIZATION_NOT_FOUND","组织单元不存在");
    }
}
