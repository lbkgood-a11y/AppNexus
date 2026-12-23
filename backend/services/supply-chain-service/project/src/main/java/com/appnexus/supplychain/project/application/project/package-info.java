/**
 * 供应链业务项目应用用例与输出端口包。
 *
 * <p>职责：编排权限规划、引用核验、金额重算、修订草稿写入、审批发起与终态回写、完结/重开与自动到期扫描。
 * 依赖边界：仅允许依赖 JDK 标准库、本子域 {@code api.project} 与 {@code domain.project}、平台公开授权与租户契约；
 * 禁止依赖 Spring Web/MVC、MyBatis、JDBC、Jackson 及本子域 {@code adapter} 包。
 * 状态：阶段 1 正式实现。</p>
 */
package com.appnexus.supplychain.project.application.project;
