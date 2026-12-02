package com.quanxiaoha.xiaohashu.count.biz.exception;

/** 仅表示计数查询的 ID 参数不合法，便于与计数写入异常区分。 */
public class CountQueryParameterException extends IllegalArgumentException {
    public CountQueryParameterException(String message) {
        super(message);
    }
}
