/** 职责：仅实现隔离回环事件投递，公开边界为已授权事件消费者，未装配生产连接。 边界：允许依赖共享事件契约和 JDK 网络接口，禁止引用业务内部实现、持久化或真实外部凭据。 */
package com.appnexus.platform.eventing.outbound;
