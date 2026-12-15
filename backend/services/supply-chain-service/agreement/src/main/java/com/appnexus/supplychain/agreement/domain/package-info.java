/**
 * 供应链协议领域层。职责为维护协议生命周期、校验修订内容以及计算协议金额。
 * 依赖边界为 JDK，由本子域应用层调用，禁止依赖平台授权、Web 和持久化实现。
 * 已实现领域规则，应用事务、数据库锁和审批桥接由后续运行接入负责。
 */
package com.appnexus.supplychain.agreement.domain;
