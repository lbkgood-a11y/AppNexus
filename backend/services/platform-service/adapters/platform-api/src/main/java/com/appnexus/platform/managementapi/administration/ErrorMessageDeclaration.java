package com.appnexus.platform.managementapi.administration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.InteractionContract;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 平台异常文案的唯一 Provider，读、预览及每种写操作独立授权。 */
@Component
public final class ErrorMessageDeclaration implements Provider {
    /** @return 与真实管理菜单和 API 对应的固定平台操作 */
    @Override public Descriptor descriptor() {
        var data = new DataAccess("PLATFORM", List.of(
            new DataResource("platform.errormessage","","异常文案","Error messages",List.of())),Map.of());
        return new Descriptor("ErrorMessage","异常文案","Error messages","platform",1,Category.LEDGER,List.of(),List.of(
            operation("list","查询异常文案","Read error messages","read","GET",""),
            operation("save","保存异常草稿","Save error draft","save","PUT","/{code}/draft"),
            operation("preview","预览异常文案","Preview error messages","preview","POST","/{code}/preview"),
            operation("publish","发布异常文案","Publish error messages","publish","POST","/{code}/publish"),
            operation("rollback","回滚异常文案","Roll back error messages","rollback","POST","/{code}/rollback")
        ),data);
    }

    private static Operation operation(String code,String zh,String en,String action,String method,String suffix) {
        String id="ErrorMessage."+code;
        return new Operation(code,zh,en,"platform.errormessage:"+action,id, new PageOperation("platform/error-messages","/platform/error-messages",zh,en,
                method,"/bff/platform/error-messages"+suffix),List.of(),
            new InteractionContract(id,1,"ErrorMessage",code,zh,en,InteractionContract.Trigger.USER_ACTION,List.of()));
    }
}
