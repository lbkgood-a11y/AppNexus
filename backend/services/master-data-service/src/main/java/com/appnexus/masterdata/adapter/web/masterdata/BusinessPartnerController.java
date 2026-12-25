package com.appnexus.masterdata.adapter.web.masterdata;
import java.util.Map;
import com.appnexus.masterdata.api.masterdata.MasterProfileFields;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import tools.jackson.databind.json.JsonMapper;
import com.appnexus.contracts.operation.ResponseReferenceNames;
import com.appnexus.contracts.operation.ResponseReferenceNames.Binding;
import com.appnexus.masterdata.api.masterdata.MasterDataManagement;

import com.appnexus.contracts.operation.*;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.*;
import org.springframework.web.bind.annotation.*;
import static com.appnexus.masterdata.api.masterdata.MasterData.*;

/** 客商管理固定 API；复用宿主 Cookie/CSRF 链，禁止客户端指定身份。 */
@RestController
@RequestMapping("/api/master-data/partner")
public final class BusinessPartnerController {
  private final MasterDataManagement service;
  /**
   * @param service 负责真实授权和事务的主数据服务 */
  private final ObjectFieldModel fields;
  private final JsonMapper json;
  public BusinessPartnerController(MasterDataManagement service,@org.springframework.beans.factory.annotation.Qualifier("businessPartnerDeclaration") com.appnexus.contracts.businessobject.BusinessObjects.Provider declaration,JsonMapper json){
    this.service=service;this.fields=declaration.fieldModel().orElseThrow();this.json=json;
  }
  /** 查询客商管理；options 缺省 false，为 true 只读业务字典；否则 id 缺省查询列表，传 UUID 查询当前租户档案及明细；geography 默认 false，为 true 返回本租户地理摘要；dataAccess 默认 false，为 true 返回客商范围内归属候选及字段限制提示，均复核业务读取权。真实鉴权、租户与并发校验由同一业务执行器负责。
   * @param organizationAction 归属候选用途，默认 read；create 或 update 还须具备对应功能权限，仅 dataAccess=true 时生效
    */
 @com.appnexus.contracts.operation.RecordAuditNames(paths={"audit","rows.audit","rows.contacts.audit","rows.bankAccounts.audit"})
  @OperationBinding(id="BusinessPartner.list",reference=true, enforceDeclaredPermission = true)
 @ResponseReferenceNames({
     @Binding(path="rows",type="organization",id="organizationId",name="organizationName"),
     @Binding(path="rows",type="dictionary:partner_nature",id="attributes.nature",name="natureName",uuid=false),
     @Binding(path="rows",type="dictionary:customer_level",id="attributes.customerLevel",name="customerLevelName",uuid=false),
     @Binding(path="rows",type="dictionary:currency",id="attributes.registeredCurrency",name="registeredCurrencyName",uuid=false),
     @Binding(path="rows",type="dictionary:staff_size",id="attributes.staffSize",name="staffSizeName",uuid=false),
     @Binding(path="rows",type="dictionary:partner_type",id="attributes.partnerType",name="partnerTypeName",uuid=false),
     @Binding(path="rows.contacts",type="dictionary:partner_contact_type",id="values.contactType",name="contactTypeName",uuid=false),
     @Binding(path="rows.bankAccounts",type="dictionary:currency",id="values.currency",name="currencyName",uuid=false),
     @Binding(path="rows",type="geography",id="attributes.countryRegion",name="countryRegionName",uuid=false),
     @Binding(path="rows",type="geography",id="attributes.registeredPlace",name="registeredPlaceName",uuid=false)})
  @GetMapping("")
  public Object list(HttpServletRequest r,@RequestParam(defaultValue="") String keyword,@RequestParam(required=false) Boolean enabled,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@RequestParam(required=false) String id,@RequestParam(defaultValue="false") boolean options,@RequestParam(defaultValue="false") boolean geography,@RequestParam(defaultValue="false") boolean dataAccess,@RequestParam(defaultValue="read") String organizationAction) {if(dataAccess)return view(MasterProfileFields.View.DATA_ACCESS,service.partnerAccess(context(r),organizationAction));if(geography)return view(MasterProfileFields.View.GEOGRAPHY,service.geographyCatalog(context(r),Kind.PARTNER));if(options)return view(MasterProfileFields.View.OPTIONS,service.dictionaryOptions(context(r),Kind.PARTNER));return view(MasterProfileFields.View.RECORDS,service.list(context(r),Kind.PARTNER,keyword,enabled,page,size,id));}
  /** 新增客商管理；真实鉴权、租户与并发校验由同一业务执行器负责。 */
  @OperationBinding(id="BusinessPartner.create",reference=true, enforceDeclaredPermission = true)
  @PostMapping("")
  public Object create(HttpServletRequest r,@RequestBody Map<String,Object> input) {return fields.operations().get("create").project(service.create(context(r),Kind.PARTNER,bind("create",input,Input.class)),"");}
  /** 编辑客商管理；真实鉴权、租户与并发校验由同一业务执行器负责。 */
  @OperationBinding(id="BusinessPartner.update",reference=true, enforceDeclaredPermission = true)
  @PutMapping("/{id}")
  public void update(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> input) {service.update(context(r),Kind.PARTNER,id,bind("update",input,Input.class));}
  /** 启停客商管理；真实鉴权、租户与并发校验由同一业务执行器负责。 */
  @OperationBinding(id="BusinessPartner.setStatus",reference=true, enforceDeclaredPermission = true)
  @PutMapping("/{id}/status")
  public void setStatus(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> input) {service.setStatus(context(r),Kind.PARTNER,id,bind("setStatus",input,Status.class));}

  /** 仅信任安全过滤器写入的上下文；响应禁止缓存含个人或合作方信息的档案。 */
  private VerifiedTenantContext context(HttpServletRequest r){
    Object value=r.getAttribute(VerifiedTenantContext.class.getName());
    if(!(value instanceof VerifiedTenantContext c))throw new Rejection(403,"MASTER_DATA_DENIED");
    return c;
  }
  private Object view(MasterProfileFields.View shape,Object authorized){
    return MasterProfileFields.view(fields,shape,json.convertValue(authorized,Object.class));
  }
  private <T> T bind(String operation,Map<String,Object> raw,Class<T> type){
    if(!fields.operations().get(operation).accepts(raw,""))throw new Rejection(400,"MASTER_DATA_INPUT_INVALID");
    try{return json.convertValue(raw,type);}catch(IllegalArgumentException|tools.jackson.core.JacksonException failure){throw new Rejection(400,"MASTER_DATA_INPUT_INVALID");}
  }}
