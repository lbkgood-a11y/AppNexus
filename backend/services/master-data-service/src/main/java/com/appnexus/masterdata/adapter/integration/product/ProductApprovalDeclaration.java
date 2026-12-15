package com.appnexus.masterdata.adapter.integration.product;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.*;
import java.util.*;
import static com.appnexus.contracts.businessobject.ObjectRecordMapping.*;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
/** 商品审批唯一对象声明与公共运行接入；保持原对象、操作、版本及数据契约，不承担业务提交或SQL。 */
@Component
@ConditionalOnProperty(name="app.workflow.engine.enabled",havingValue="true")
public final class ProductApprovalDeclaration implements Provider {
 /** 专用提交返回的 version 是冻结后的 productVersion；请求中的 version 是提交前的并发依据。 */
 private static final ObjectFieldModel MODEL=new ObjectFieldModel(Map.ofEntries(
       Map.entry("id",new ObjectFieldModel.Field("UUID","md_product_approval.id，服务端生成的审批申请标识")),
       Map.entry("tenantId",new ObjectFieldModel.Field("UUID","md_product_approval.tenant_id，可信商品租户")),
       Map.entry("productId",new ObjectFieldModel.Field("UUID","md_product_approval.product_id，授权后锁定的商品")),
       Map.entry("requestKey",new ObjectFieldModel.Field("UUID","md_product_approval.request_key，已校验的 Idempotency-Key")),
       Map.entry("productVersion",new ObjectFieldModel.Field("LONG","md_product_approval.product_version，发起审批时冻结的商品版本；公共工作流事实")),
       Map.entry("applicantId",new ObjectFieldModel.Field("UUID","md_product_approval.applicant_id，已验证的申请人")),
       Map.entry("organizationId",new ObjectFieldModel.Field("UUID","md_product_approval.organization_id，来自请求并复核有效任职")),
       Map.entry("state",new ObjectFieldModel.Field("TEXT","md_product_approval.state，服务端审批状态机")),
       Map.entry("instanceId",new ObjectFieldModel.Field("TEXT","md_product_approval.instance_id，工作流启动回执")),
       Map.entry("resolutionId",new ObjectFieldModel.Field("TEXT","md_product_approval.resolution_id，公共操作执行决议")),
       Map.entry("basisSnapshot",new ObjectFieldModel.Field("JSON","md_product_approval.basis_snapshot，商品当前版本的冻结依据")),
       Map.entry("pendingProduct",new ObjectFieldModel.Field("UUID","md_product_approval.pending_product，数据库由 state 和 product_id 生成的占用键")),
       Map.entry("deliveryId",new ObjectFieldModel.Field("TEXT","md_product_approval.delivery_id，工作流终态的幂等交付标识")),
       Map.entry("createdBy",new ObjectFieldModel.Field("UUID","md_product_approval.created_by，可信创建账号")),
       Map.entry("createdAt",new ObjectFieldModel.Field("TIMESTAMP","md_product_approval.created_at，数据库 UTC 时间")),
       Map.entry("updatedBy",new ObjectFieldModel.Field("UUID","md_product_approval.updated_by，可信修改账号")),
       Map.entry("updatedAt",new ObjectFieldModel.Field("TIMESTAMP","md_product_approval.updated_at，数据库 UTC 时间")),
       Map.entry("basisVersion",new ObjectFieldModel.Field("LONG","md_product_v1.version，提交请求 version 与加锁后的版本比较"))),
       Map.of("submit",new ObjectFieldModel.Access(Set.of("id","instanceId","productVersion"),Set.of("basisVersion","organizationId"))));
 @Override public Optional<ObjectFieldModel> fieldModel(){return Optional.of(MODEL);}
 private static final List<Field> FIELDS=List.of(new Field("productVersion","商品版本","Product version","NUMBER","",true));
 private static final Operation SUBMIT=new Operation("submit","提交商品审核","Submit product approval","masterdata.product.approval:submit","ProductApproval.submit",new PageOperation("master-data/product","/master-data/product","商品档案","Products","POST","/api/master-data/product/{id}/approval"),List.of(),new InteractionContract("ProductApproval.submit",1,"ProductApproval","submit","提交商品审核","Submit product approval",InteractionContract.Trigger.USER_ACTION,List.of(new InteractionContract.Capability(InteractionContract.Service.WORKFLOW,InteractionContract.Completion.CALLBACK,"productApproval","approval",FIELDS,Set.of("APPROVED","REJECTED","WITHDRAWN"),"product.approval",1))));
 @Override public Descriptor descriptor(){return new Descriptor("ProductApproval","商品审核申请","Product approval","master-data",2,Category.TRANSACTION,FIELDS,List.of(SUBMIT),new DataAccess("TENANT",List.of(new DataResource("masterdata.product.approval","","商品审核申请","Product approvals",List.of(new DataField("productVersion","商品版本","Product version","TEXT",Set.of("READ_ONLY","HIDDEN"))))),Map.of("submit",Set.of("ALL"))));}

 private BusinessObjectRuntime runtime;
 /** Spring装配与测试共用固定对象运行器，不再手写审批取数及回执SQL。 */
 @org.springframework.beans.factory.annotation.Autowired
 public void runtimeFactory(ObjectRecordRuntimeFactory factory){runtime=factory.create(this,recordMapping(),(c,id,operation,service)->{});}
 @Override public BusinessObjectRuntime runtime(){return Objects.requireNonNull(runtime,"OBJECT_RUNTIME_NOT_ASSEMBLED");}
 /** 商品审核使用二进制UUID与现有冻结版本，不改变商品正文所有权。 */
 public static ObjectRecordMapping recordMapping(){
   var binary=Encoding.BINARY_UUID;return new ObjectRecordMapping("md_product_approval",null,null,new Column("organization_id",binary),new Column("applicant_id",binary),
      "product_version","state","instance_id","delivery_id",null,Map.of("productVersion",new Value(new Column("product_version",Encoding.TEXT),Transform.VALUE,0)),
      Map.of("submit",new Transition(Set.of("SUBMITTED"),null,false)),null,true);
 }

}
