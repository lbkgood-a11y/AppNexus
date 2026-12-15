package com.appnexus.printing.adapter.web;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import static com.appnexus.printing.adapter.web.PrintFieldProjection.field;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 打印设备专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class PrintDeviceDeclaration implements Provider {
    /** 原 Provider 持有本对象的字段及打印契约值；输出上限与专用、公共入口共用。 */
    static final PrintFieldProjection FIELDS=fields();
    private static PrintFieldProjection fields(){
        var fields=new java.util.LinkedHashMap<>(Map.ofEntries(
                field("queue.tenantId","UUID","print_agent_queue.tenant_id，可信租户归属"),
                field("queue.siteCode","TEXT","print_agent_queue.site_code，代理站点编码，1—64 字符"),
                field("queue.agentId","TEXT","print_agent_queue.agent_id，代理实例标识，1—128 字符"),
                field("queue.agentPrincipal","TEXT","print_agent_queue.agent_principal，上报时可信认证账号或机密客户端标识；历史记录为空，不推断身份"),
                field("queue.queueName","TEXT","print_agent_queue.queue_name，客户端发现的系统队列名，1—255 字符"),
                field("queue.seenAt","TIMESTAMP","print_agent_queue.seen_at，最后上报时间，超过 120 秒视为离线"),
                field("queue.audit.createdBy","UUID","print_agent_queue.created_by，可信创建账号，历史未知保留空值"),
                field("queue.audit.createdAt","TIMESTAMP","print_agent_queue.created_at，数据库 UTC 创建时间"),
                field("queue.audit.updatedBy","UUID","print_agent_queue.updated_by，可信修改账号，历史未知保留空值"),
                field("queue.audit.updatedAt","TIMESTAMP","print_agent_queue.updated_at，数据库 UTC 修改时间"),
                field("queue.id","LONG","print_agent_queue.id，数据库生成的记录主键"),
                field("tenantId","UUID","print_device.tenant_id，可信租户归属"),
                field("id","UUID","print_device.id，业务端口持久化记录"),
                field("code","TEXT","print_device.code，租户内设备稳定编码"),
                field("name","TEXT","print_device.name，业务端口持久化记录"),
                field("siteCode","TEXT","print_device.site_code，代理站点编码，决定任务领取范围"),
                field("systemName","TEXT","print_device.system_name，操作系统打印队列名称"),
                field("capabilities","JSON","print_device.capabilities_json，纸张、DPI、彩色、双面和切纸能力；缺省为空对象"),
                field("enabled","BOOLEAN","print_device.enabled，业务端口持久化记录"),
                field("lastSeenAt","TIMESTAMP","print_device.last_seen_at，业务端口持久化记录"),
                field("audit.createdBy","UUID","print_device.created_by，可信创建账号，历史未知保留空值"),
                field("createdAt","TIMESTAMP","print_device.created_at，数据库 UTC 创建时间"),
                field("audit.updatedBy","UUID","print_device.updated_by，可信修改账号，历史未知保留空值"),
                field("updatedAt","TIMESTAMP","print_device.updated_at，数据库 UTC 修改时间")));
        for(String name:List.of("createdBy","createdAt","updatedBy","updatedAt","createdByName","updatedByName"))
            fields.putIfAbsent("audit."+name,new ObjectFieldModel.Field(name.endsWith("At")?"TIMESTAMP":name.endsWith("By")?"UUID":"TEXT","RecordAuditSource 根据记录 ID 返回的受控 "+name));
        fields.put("identity.tenantId",new ObjectFieldModel.Field("UUID","可信代理认证上下文中的 tenantId"));
        fields.put("identity.tenantName",new ObjectFieldModel.Field("TEXT","platform_tenant.name，根据代理固定租户读取"));
        fields.put("identity.clientId",new ObjectFieldModel.Field("TEXT","PrintContext.actorId，权限复核通过的代理客户端"));
        fields.put("site",new ObjectFieldModel.Field("TEXT","队列上报提交的站点，原用例复核代理身份后保存至 print_agent_queue.site_code"));
        fields.put("agent",new ObjectFieldModel.Field("TEXT","上报代理实例，与 print_agent_queue.agent_id 及机器身份绑定"));
        fields.put("queues",new ObjectFieldModel.Field("TEXT_LIST","上报的队列名集合，每项经校验后写入 print_agent_queue.queue_name"));
        fields.put("accepted",new ObjectFieldModel.Field("BOOLEAN","队列报告事务提交的确认"));
        var row=Set.of("id","code","name","siteCode","systemName","capabilities","enabled","lastSeenAt","createdAt");
        var list=new java.util.HashSet<>(row);fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(list::add);
        var input=Set.of("code","name","siteCode","systemName","capabilities","enabled");
        var ops=Map.of("list",new ObjectFieldModel.Access(list,Set.of()),"create",new ObjectFieldModel.Access(row,input),
                "update",new ObjectFieldModel.Access(row,input),"agentIdentity",new ObjectFieldModel.Access(Set.of("identity.tenantId","identity.tenantName","identity.clientId"),Set.of()),
                "reportQueues",new ObjectFieldModel.Access(Set.of("accepted"),Set.of("site","agent","queues")),
                "discoverQueues",new ObjectFieldModel.Access(Set.of("queue.siteCode","queue.agentId","queue.queueName","queue.seenAt"),Set.of()));
        return new PrintFieldProjection(new ObjectFieldModel(fields,ops),Map.of("site_code","siteCode","system_name","systemName",
                "capabilities_json","capabilities","last_seen_at","lastSeenAt","created_at","createdAt","agent_id","agentId","queue_name","queueName","seen_at","seenAt"),Set.of("capabilities"));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(FIELDS.model);}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("print.device", "", "打印设备", "Print devices", List.of()),
                new DataResource("print.device.queue", "print.device", "设备队列", "Device queues", List.of())), Map.of());
        return new Descriptor("PrintDevice", "打印设备", "Print Device", "print", 2, Category.MASTER_DATA, List.of(), List.of(
                operation("PrintDevice", "discoverQueues", "打印设备：发现设备队列", "View client queues", "print.device:manage",
                        new PageOperation("print/index", "/print/management", "打印设备：发现设备队列", "View client queues", "GET", "/api/printing/client-queues")),
                operation("PrintDevice", "list", "打印设备：查看列表", "View devices", "print.device:manage",
                        new PageOperation("print/index", "/print/management", "打印设备：查看列表", "View devices", "GET", "/api/printing/devices")),
                operation("PrintDevice", "create", "打印设备：新增", "Create device", "print.device:manage",
                        new PageOperation("print/index", "/print/management", "打印设备：新增", "Create device", "POST", "/api/printing/devices")),
                operation("PrintDevice", "update", "打印设备：修改", "Edit device", "print.device:manage",
                        new PageOperation("print/index", "/print/management", "打印设备：修改", "Edit device", "PUT", "/api/printing/devices/{id}")),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("PrintDevice", "agentIdentity", "查询打印代理身份", "Read print agent identity", ""),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("PrintDevice", "reportQueues", "上报打印代理队列", "Report print queues", "")), access);
    }
}
