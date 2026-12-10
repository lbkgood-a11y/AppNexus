package com.appnexus.platform.security;

import com.appnexus.platform.tenant.TaskManagement;
import com.appnexus.contracts.data.TransactionalBusinessEvents;
import com.appnexus.error.AppException;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.*;
import org.springframework.context.annotation.Configuration;

/** 共享租约的 Outbox 调度器，权限事件与业务事件按类型独立分派。 */
@Configuration(proxyBeanMethods=false)
@EnableScheduling
public class AuthorityEventWorker {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AuthorityEventWorker.class);
    private final ReliableEvents events;
    private final com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations operations;
    private final boolean enabled;
    private final Map<TransactionalBusinessEvents.Type, Map<String,TransactionalBusinessEvents.Consumer>> consumers;
    private final AtomicBoolean running=new AtomicBoolean();
    /** 只串行化单实例内的短租约领取，防止同时扫描时跳过整批候选。消费事务在锁外独立运行。 */
    private final Object claimMonitor=new Object();

    private java.util.Optional<ReliableEvents.Event> claimNext(boolean actionsOnly){
        synchronized(claimMonitor){
            return actionsOnly?events.claimAction():events.claim();
        }
    }
    /**
     * @param events 共享租约及幂等端口
     * @param operations 统一业务对象的定时系统操作准入
     * @param enabled 默认 true；关闭后事件保留待消费，不影响权威同步撤权
     */
    public AuthorityEventWorker(ReliableEvents events,com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations operations,
            boolean enabled){
        this(events,operations,enabled,List.of());
    }

    /**
     * @param events 共享事务 Outbox
     * @param operations 固定调度入口的统一权限
     * @param enabled 是否启用调度，默认启用
     * @param handlers 启动期配置的固定类型消费者，同类型内消费者标识必须唯一
     */
    @Autowired
    public AuthorityEventWorker(ReliableEvents events,com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations operations,
            @Value("${app.events.worker.enabled:true}") boolean enabled,List<TransactionalBusinessEvents.Consumer> handlers){
        this.events=events;
        this.operations=operations;
        this.enabled=enabled;
        consumers=ReliableEvents.registrations(handlers);
    }
    /** 每 5 秒最多处理 20 条，租户事件必须保持数据库返回的边界；实例崩溃依赖 30 秒租约恢复。 */
    @Scheduled(fixedDelayString="${app.events.worker.delay:5000}")
    public void process(){
        if(!enabled||!running.compareAndSet(false,true))return;
        try{
            // 在领取或重置任何记录前，复核调度入口和统一声明的绑定。
            operations.require(TaskManagement.PROCESS_EVENTS,TaskManagement.EVENT_WORKER_AUTHORITY);
            for(int index=0;index<20;index++){
                var claimed=claimNext(false);
                if(claimed.isEmpty())break;
                attempt(claimed.get());
            }
        }finally{running.set(false);}
    }

    /** 三个独立平台消费者只领取操作事件。与原扫描器共用跳锁租约，每次只持有一条投递。 */
    private void processActions(){
        if(!enabled)return;
        operations.require(TaskManagement.PROCESS_EVENTS,TaskManagement.EVENT_WORKER_AUTHORITY);
        operations.require("BusinessObject.dispatchOperation","system.businessobject:dispatch");
        for(int i=0;i<5;i++){
            var next=claimNext(true);
            if(next.isEmpty())return;
            attempt(next.get());
        }
    }

    /** 固定消费通道一，延迟单位毫秒，使用原平台事件扫描间隔。 */
    @Scheduled(fixedDelayString="${app.events.worker.delay:5000}",scheduler="objectActionScheduler")
    public void processFirst(){processActions();}
    /** 固定消费通道二，独立订阅调度，禁止传递请求线程状态。 */
    @Scheduled(fixedDelayString="${app.events.worker.delay:5000}",scheduler="objectActionScheduler")
    public void processSecond(){processActions();}
    /** 固定消费通道三，每个目标均进入独立的可靠消费事务。 */
    @Scheduled(fixedDelayString="${app.events.worker.delay:5000}",scheduler="objectActionScheduler")
    public void processThird(){processActions();}

    /** 宿主管理专用调度器生命周期，三条消费通道不替换默认任务调度器。 */
    @org.springframework.context.annotation.Bean(defaultCandidate=false)
    public static org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler objectActionScheduler(){
        var scheduler=new org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler();
        scheduler.setPoolSize(3);
        scheduler.setThreadNamePrefix("object-action-");
        return scheduler;
    }

    /** 单投递失败只更新自己的租约与尝试历史，兄弟分支独立提交。 */
    private void attempt(ReliableEvents.Event event){
                try{dispatch(event);}catch(SecurityException|IllegalArgumentException permanent){events.fail(event,true);}
                catch(com.appnexus.error.ProtocolRejection rejection){
                    // 拒绝和非法输入不能等待未来授权变化后自动重放。冲突及临时故障保留已有退避。
                    events.fail(event,"OBJECT_ACTION".equals(event.type())&&
                        (rejection.status()==400||rejection.status()==401||rejection.status()==403||rejection.status()==404));
                }
                catch(AppException failure){
                    // 原门禁以 SecurityException 拒绝且不重试，迁移为契约异常后保留终止语义。
                    var kind = failure.definition().kind();
                    boolean permanent = kind == AppException.Kind.EXECUTION_CONTRACT
                        || kind == AppException.Kind.ACCESS_DENIED || kind == AppException.Kind.INVALID_REQUEST;
                    LOG.warn("事件消费失败 event={} code={} reason={} permanent={}", event.id(), failure.definition().code(),
                        failure.reason()==null?"none":failure.reason().name(), permanent);
                    events.fail(event,permanent);
                }catch(RuntimeException transientFailure){events.fail(event,false);}
    }

    private void dispatch(ReliableEvents.Event event) {
        if (ReliableEvents.AUTHORITY_CONSUMER.equals(event.consumer())
                && ("AUTHORITY_INVALIDATED".equals(event.type()) || "INTEGRATION_AUTHORITY_CHANGED".equals(event.type()))) {
            events.consume(event,"authority-invalidation",event.tenant(),()->{
                // 权限版本已在业务事务推进，消费不能再次扩大或恢复授权。
                org.slf4j.LoggerFactory.getLogger(getClass()).info("authority invalidation consumed event={} tenant={} type={}",event.id(),event.tenant(),event.type());
            });
            return;
        }
        var type=TransactionalBusinessEvents.Type.valueOf(event.type());
        var handler=consumers.getOrDefault(type,Map.of()).get(event.consumer());
        if(handler==null || ReliableEvents.PLATFORM.equals(event.tenant())) {
            throw new SecurityException("业务事件缺少可信租户或固定消费者");
        }
        var delivery=new TransactionalBusinessEvents.Delivery(event.id(),event.tenant(),type,UUID.fromString(event.aggregate()));
        events.consume(event,handler.consumerId(),event.tenant(),()->handler.consume(delivery));
    }
}
