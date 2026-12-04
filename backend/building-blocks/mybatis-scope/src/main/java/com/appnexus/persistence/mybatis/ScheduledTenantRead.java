package com.appnexus.persistence.mybatis;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 为固定的租户聚合 SELECT 显式开放一个后台读取权限。HTTP 仍使用原可信上下文。 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ScheduledTenantRead {
    /** @return 唯一已声明的进程内系统读取权限编码 */
    String value();
}
