/**
 * 供应链业务项目领域规则单元测试包。
 *
 * <p>职责：验证状态机、多币种/6 位税率与佣金计算、双单位换算、结构化业务要素校验（含 PUR121）及父项目防环。
 * 依赖边界：仅允许依赖 JUnit 5 与本子域 {@code domain.project}，不引入 Spring 或数据库。
 * 状态：阶段 1 单元测试。</p>
 */
package com.appnexus.supplychain.project.domain.project;
