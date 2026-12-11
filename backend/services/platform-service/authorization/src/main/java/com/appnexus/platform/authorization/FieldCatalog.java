package com.appnexus.platform.authorization;

import java.util.List;

/** 统一字段目录；实现由统一业务对象声明派生，保存策略与响应执行使用同一份目录。 */
public interface FieldCatalog {
    /** 返回指定管理域内已声明且已通过启动校验的字段。 */
    List<FieldSecurity.Descriptor> list(PermissionCatalog.ScopeType scope);

    /** 仅供已通过角色管理授权的同事务调用，按真实租户装载扩展字段，禁止跨租户缓存。 */
    interface Extensions {
        /** @param tenant 已签发字段目录读取许可的租户 @return 不含记录值的字段定义 */
        List<FieldSecurity.Descriptor> fields(java.util.UUID tenant);
    }
}
