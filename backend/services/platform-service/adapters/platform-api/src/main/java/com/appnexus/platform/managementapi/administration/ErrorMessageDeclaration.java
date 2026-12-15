package com.appnexus.platform.managementapi.administration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.InteractionContract;
import java.util.List;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 平台异常文案的唯一 Provider，读、预览及每种写操作独立授权。 */
@Component
public final class ErrorMessageDeclaration implements Provider {
    private static final ObjectFieldModel MODEL = model();
    private static ObjectFieldModel model(){
        var templates=Set.of("draft.templates.zh","draft.templates.en");
        var draft=Set.of("draft.templates.zh","draft.templates.en","draft.version");
        var list=new java.util.HashSet<>(draft);
        list.addAll(Set.of("code","owner","category","status","parameters","modules","categories","statuses","parametersKnown",
                "publishedVersion","history.version","history.templates.zh","history.templates.en","history.actor","history.at"));
        return new ObjectFieldModel(Map.ofEntries(
            field("id","UUID","platform_error_message.id","文案草稿 UUID"),
            field("code","TEXT","platform_error_message.error_code","稳定公开错误码"),
            field("draft.templates.zh","TEXT","platform_error_message.text_zh","简体中文待发布纯文本"),
            field("draft.templates.en","TEXT","platform_error_message.text_en","英文待发布纯文本"),
            field("draft.version","LONG","platform_error_message.version","编辑、发布和回滚的并发版本，从 0 开始"),
            field("createdBy","UUID","platform_error_message.created_by","创建草稿的可信账号 UUID"),
            field("createdAt","TIMESTAMP","platform_error_message.created_at","数据库生成的创建 UTC 时间"),
            field("updatedBy","UUID","platform_error_message.updated_by","最近修改的可信账号 UUID"),
            field("updatedAt","TIMESTAMP","platform_error_message.updated_at","数据库生成的修改 UTC 时间"),
            field("history.id","UUID","platform_error_message_revision.id","不可变发布版本 UUID"),
            field("history.code","TEXT","platform_error_message_revision.error_code","对应稳定错误码"),
            field("history.version","LONG","platform_error_message_revision.version","发布或回滚产生的单调版本"),
            field("history.contract","TEXT","platform_error_message_revision.contract","发布时的分类和参数定义签名"),
            field("history.templates.zh","TEXT","platform_error_message_revision.text_zh","已发布简体中文"),
            field("history.templates.en","TEXT","platform_error_message_revision.text_en","已发布英文"),
            field("history.actor","UUID","platform_error_message_revision.created_by","可信发布或回滚账号 UUID"),
            field("history.at","TIMESTAMP","platform_error_message_revision.created_at","数据库生成的发布 UTC 时间"),
            field("history.updatedBy","UUID","platform_error_message_revision.updated_by","不可变版本的原发布账号 UUID"),
            field("history.updatedAt","TIMESTAMP","platform_error_message_revision.updated_at","不可变版本的原发布 UTC 时间"),
            field("owner","TEXT","ErrorMessageService.list","运行时错误定义及 SourceErrorCatalog 中的 owner"),
            field("category","TEXT","ErrorMessageService.list","运行时错误定义及 SourceErrorCatalog 中的 category"),
            field("status","INTEGER","ErrorMessageService.list","运行时错误定义及 SourceErrorCatalog 中的 status"),
            field("parameters","TEXT_LIST","ErrorMessageService.list","运行时错误定义及 SourceErrorCatalog 中的 parameters"),
            field("modules","TEXT_LIST","ErrorMessageService.list","运行时错误定义及 SourceErrorCatalog 中的 modules"),
            field("categories","TEXT_LIST","ErrorMessageService.list","运行时错误定义及 SourceErrorCatalog 中的 categories"),
            field("statuses","INTEGER_LIST","ErrorMessageService.list","运行时错误定义及 SourceErrorCatalog 中的 statuses"),
            field("parametersKnown","BOOLEAN","ErrorMessageService.list","运行时错误定义及 SourceErrorCatalog 中的 parametersKnown"),
            field("publishedVersion","LONG","platform_error_message_revision.version","已发布的当前版本"),
            field("preview.zh","TEXT","ErrorMessageService.preview","用安全参数样值渲染的中文模板"),
            field("preview.en","TEXT","ErrorMessageService.preview","用安全参数样值渲染的英文模板")),
                Map.of("list",new ObjectFieldModel.Access(list,Set.of()),"save",new ObjectFieldModel.Access(draft,draft),
                        "preview",new ObjectFieldModel.Access(Set.of("preview.zh","preview.en"),templates),
                        "publish",new ObjectFieldModel.Access(Set.of(),Set.of("draft.version")),
                        "rollback",new ObjectFieldModel.Access(Set.of(),Set.of("draft.version","history.version"))));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source,String origin){
        return Map.entry(key,new ObjectFieldModel.Field(type,source+"，"+origin));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static ObjectFieldModel.Access access(String operation){return MODEL.operations().get(operation);}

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
