/** 职责：隔离回环消费者协议测试，仅使用测试进程内临时密钥和端口，无生产入口。 边界：允许依赖共享事件契约和 JDK 网络接口，禁止引用业务内部实现、持久化或真实外部凭据。 */
package com.appnexus.platform.eventing.outbound;
