package com.appnexus.contracts.printing;

import com.appnexus.error.ProtocolRejection;

/** 打印公开拒绝，供打印与跨领域适配器保持公开码及状态兼容。 */
public class PrintRejection extends ProtocolRejection {
    /**
     * @param code 稳定公开码，不包含打印正文或基础设施细节
     * @param status 原打印协议错误状态
     */
    public PrintRejection(String code, int status) {
        super(code, status);
    }
}
