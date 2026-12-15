package com.appnexus.supplychain.agreement.api.agreement;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;

/**
 * 协议接口的稳定业务拒绝。除平台统一错误码外，可携带输入字段位置和面向用户的中文说明，
 * 不包含数据库、内部策略或他人记录的存在性信息。
 */
public final class AgreementRejection extends Rejection {
    private final String field;
    private final String detail;

    /**
     * @param status HTTP 状态
     * @param code 稳定业务错误码
     */
    public AgreementRejection(int status, String code) {
        this(status, code, null, null);
    }

    /**
     * @param status HTTP 状态
     * @param code 稳定业务错误码
     * @param field 发生校验错误的输入字段，集合索引从零开始；与具体字段无关时为空
     * @param detail 面向用户的中文说明，不含敏感原文
     */
    public AgreementRejection(int status, String code, String field, String detail) {
        super(status, code);
        this.field = field;
        this.detail = detail;
    }

    /** @return 发生校验错误的输入字段，可空 */
    public String field() {
        return field;
    }

    /** @return 面向用户的中文说明，可空 */
    public String detail() {
        return detail;
    }
}
