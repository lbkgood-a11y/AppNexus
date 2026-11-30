package com.appnexus.platform;
import com.appnexus.contracts.businessobject.BusinessObjects.*;

import com.appnexus.contracts.businessobject.*;
import static com.appnexus.contracts.businessobject.ObjectRecordMapping.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/** 第三个对象仅声明字段/状态映射，复用生产工厂；不实现运行器或能力处理器。 */
@SpringBootTest
@ActiveProfiles("local")
class MappedObjectContractTest extends DatabaseTestSupport {
  @Autowired ObjectRecordRuntimeFactory factory;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager manager;
  @org.springframework.transaction.annotation.Transactional
  @Test void thirdObjectNeedsOnlyContractAndMapping(){
    // 使用已审核白名单的固定表，第三个对象仅替换受控字段投影和状态映射。
    {
      var operation=new Operation("submit","提交","Submit","test.contract:submit","ThirdContract.submit",null,List.of(),new InteractionContract("ThirdContract.submit",1,"ThirdContract","submit","提交","Submit",InteractionContract.Trigger.USER_ACTION,List.of(new InteractionContract.Capability(InteractionContract.Service.BUSINESS,InteractionContract.Completion.SYNCHRONOUS,"ThirdContract.submit","",List.of(new Field("label","名称","Label","TEXT","",true)),Set.of(),"third.data",1))));
      Provider provider=()->new Descriptor("ThirdContract","第三对象","Third object","test",1,Category.TRANSACTION,List.of(),List.of(operation));
      var binary=Encoding.BINARY_UUID;
      var mapping=new ObjectRecordMapping("md_product_approval",null,null,new Column("organization_id",binary),
          new Column("applicant_id",binary),"product_version","state","instance_id","delivery_id",null,
          Map.of("label",new Value(new Column("request_key",binary),Transform.VALUE,0)),
          Map.of("submit",new Transition(Set.of("SUBMITTED"),"APPROVED",false)),null,true);
      var runtime=factory.create(provider,mapping,(c,id,op,service)->{});
      String tenant=UUID.randomUUID().toString(),id=UUID.randomUUID().toString(),actor=UUID.randomUUID().toString();
      String organization=UUID.randomUUID().toString(),product=UUID.randomUUID().toString(),request=UUID.randomUUID().toString();
      jdbc.update("INSERT INTO md_product_v1(id,tenant_id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'MAPPED','映射验收商品')",product,tenant);
      jdbc.update("""
          INSERT INTO md_product_approval(id,tenant_id,product_id,request_key,product_version,applicant_id,organization_id,basis_snapshot)
          VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),1,UUID_TO_BIN(?),UUID_TO_BIN(?),JSON_OBJECT())
          """,id,tenant,product,request,actor,organization);
      var context=new Context(tenant,actor,UUID.randomUUID().toString());var tx=new TransactionTemplate(manager);
      assertThat(String.valueOf(tx.execute(status->runtime.read(context,"ThirdContract",id,"submit",1,Set.of("label"))).values().get("label"))).isEqualToIgnoringCase(request);
      assertThatThrownBy(()->tx.execute(status->runtime.read(new Context(UUID.randomUUID().toString(),actor,UUID.randomUUID().toString()),"ThirdContract",id,"submit",1,Set.of()))).isInstanceOf(Rejection.class);
      assertThatThrownBy(()->tx.execute(status->runtime.read(context,"ThirdContract",id,"submit",2,Set.of()))).hasMessage("BUSINESS_OBJECT_VERSION_CONFLICT");
      tx.execute(status->runtime.execute(context,"ThirdContract",id,"submit",1,Map.of()));
      assertThat(jdbc.queryForObject("SELECT state FROM md_product_approval WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",String.class,tenant,id)).isEqualTo("APPROVED");
      assertThat(jdbc.queryForObject("SELECT BIN_TO_UUID(updated_by) FROM md_product_approval WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",String.class,tenant,id)).isEqualTo(actor);
      assertThatThrownBy(()->tx.execute(status->runtime.execute(context,"ThirdContract",id,"submit",1,Map.of()))).hasMessage("BUSINESS_OBJECT_STATE_CONFLICT");
    }
  }
}
