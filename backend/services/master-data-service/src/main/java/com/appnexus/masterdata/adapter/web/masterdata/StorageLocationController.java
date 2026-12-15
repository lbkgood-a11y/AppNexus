package com.appnexus.masterdata.adapter.web.masterdata;
import com.appnexus.masterdata.api.masterdata.MasterDataManagement;

import com.appnexus.contracts.operation.*;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.*;
import tools.jackson.databind.json.JsonMapper;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import static com.appnexus.masterdata.api.masterdata.MasterData.*;

/** 库位管理固定 API；复用宿主 Cookie/CSRF 链，禁止客户端指定身份。 */
@RestController
@RequestMapping("/api/master-data/storage-location")
public final class StorageLocationController {
  private final MasterDataManagement service;
  private final JsonMapper json;
  /**
   * @param service 负责真实授权和事务的主数据服务
   * @param json 宿主配置的 JSON 映射器，在检查原始字段后绑定业务输入
   */
  public StorageLocationController(MasterDataManagement service, JsonMapper json) {
    this.service = service;
    this.json = json;
  }
  /** 查询本租户档案；scope 为直属上级编码，缺省不限；page 从1开始，size 为1–100条，默认20；id 缺省分页，指定UUID读取详情。 */
  @OperationBinding(id="StorageLocation.list",reference=true)
  @RecordAuditNames(paths={"rows.audit"})
  @GetMapping("")
  public Object list(HttpServletRequest r,@RequestParam(defaultValue="") String keyword,@RequestParam(required=false) Boolean enabled,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@RequestParam(required=false) String id,@RequestParam(defaultValue="") String scope) {
    var result = service.list(context(r), Kind.STORAGE_LOCATION, keyword, enabled, page, size, id, scope);
    return MasterRecordFieldModel.page(Kind.STORAGE_LOCATION, "list", result.rows(), result.total(), json);
  }
  /** 新增库位；上级必须为当前租户启用档案，编码创建后不可修改，初始启用。 */
  @OperationBinding(id="StorageLocation.create",reference=true)
  @PostMapping("")
  public Object create(HttpServletRequest r,@RequestBody Map<String,Object> input) {
    var command = MasterRecordFieldModel.input(Kind.STORAGE_LOCATION, "create", input, json, Input.class);
    var result = service.create(context(r), Kind.STORAGE_LOCATION, command);
    return MasterRecordFieldModel.of(Kind.STORAGE_LOCATION).operations().get("create").project(result,"");
  }
  /** 编辑库位管理；真实鉴权、租户与并发校验由同一业务执行器负责。 */
  @OperationBinding(id="StorageLocation.update",reference=true)
  @PutMapping("/{id}")
  public void update(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> input) {
    var command = MasterRecordFieldModel.input(Kind.STORAGE_LOCATION, "update", input, json, Input.class);
    service.update(context(r), Kind.STORAGE_LOCATION, id, command);
  }
  /** 启停库位管理；真实鉴权、租户与并发校验由同一业务执行器负责。 */
  @OperationBinding(id="StorageLocation.setStatus",reference=true)
  @PutMapping("/{id}/status")
  public void setStatus(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> input) {
    var command = MasterRecordFieldModel.input(Kind.STORAGE_LOCATION, "setStatus", input, json, Status.class);
    service.setStatus(context(r), Kind.STORAGE_LOCATION, id, command);
  }

  /** 仅信任安全过滤器写入的上下文；响应禁止缓存含个人或合作方信息的档案。 */
  private VerifiedTenantContext context(HttpServletRequest r){
    Object value=r.getAttribute(VerifiedTenantContext.class.getName());
    if(!(value instanceof VerifiedTenantContext c))throw new Rejection(403,"MASTER_DATA_DENIED");
    return c;
  }
}
