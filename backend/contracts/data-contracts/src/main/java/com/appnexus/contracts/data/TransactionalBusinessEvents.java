package com.appnexus.contracts.data;

import java.util.Set;
import java.util.UUID;

/** 组合应用同库 Outbox 的公开业务契约。事件只携带稳定引用，数据由所属模块重读。 */
public interface TransactionalBusinessEvents {
    /** 当前接入的持久事件类型。 */
    enum Type { INBOUND_RECEIPT_POSTED, INBOUND_QUALITY_DECIDED, OBJECT_ACTION }

    /**
     * @param tenant 可信租户 UUID，禁止使用平台零 UUID
     * @param type 已接入的版本化业务事件类型
     * @param subjectId 该类型规定的单据 UUID，禁止存储原始业务数据
     * @return 事务提交后可领取的事件 UUID
     * @throws RuntimeException 当前没有业务事务或事件追加失败
     */
    UUID publish(UUID tenant, Type type, UUID subjectId);

    /** 已领取且待以同库消费事务处理的事件引用。 */
    record Delivery(UUID id, UUID tenant, Type type, UUID subjectId) {}

    /**
     * 已装配出站连接的只读协议说明。不得包含端点、密钥、租户数据或业务正文。
     * @param protocol 稳定协议及版本标识
     * @param timeoutMillis 单次连接或读取超时，单位毫秒
     * @param attempts 每次消费允许的最大写入请求数
     * @param reconciliationRequired 当前实例存在结果未知的请求，须先对账
     */
    record Connector(String protocol,int timeoutMillis,int attempts,boolean reconciliationRequired){
        /** 只接受固定协议编码与正数上限，禁止以配置值透传任意地址。 */
        public Connector{
            if(protocol==null||!protocol.matches("[A-Z][A-Z0-9_]{1,63}")||timeoutMillis<1||attempts<1)
                throw new IllegalArgumentException("INVALID_CONNECTOR_DESCRIPTOR");
        }
    }

    /** 组合应用事件分派端口，同类型允许多个稳定标识不同的事务消费者。 */
    interface Consumer {
        /** @return 当前消费者处理的稳定类型集合 */
        Set<Type> types();
        /** @return 消费幂等使用的固定名称 */
        String consumerId();
        /** 发布事务只按服务端固定连接归属选择接收者。内部订阅沿用全租户分派，消费仍须独立授权。 */
        default boolean acceptsTenant(UUID tenant){return true;}
        /** @return 当前已装配出站协议的脱敏投影，内部订阅者缺省不提供 */
        default Connector connector(){return null;}
        /**
         * @param delivery 可信调度器已领取的引用，本方法在平台消费事务中运行
         * @throws RuntimeException 消费失败，副作用与回执一起回滚
         */
        void consume(Delivery delivery);
        /** 租约耗尽或永久失败后在失败确认事务中调用。默认维持原手动处理机制。 */
        default void exhausted(Delivery delivery){}

    }
}
