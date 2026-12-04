package com.apqp.common.core;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 统一响应体。所有 REST 接口返回该结构。
 *
 * @param code    0 表示成功，非 0 为业务错误码
 * @param message 提示信息
 * @param data    业务数据
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record R<T>(int code, String message, T data) {

    public static final int SUCCESS = 0;
    public static final int ERROR = 500;

    public static <T> R<T> ok() {
        return new R<>(SUCCESS, "ok", null);
    }

    public static <T> R<T> ok(T data) {
        return new R<>(SUCCESS, "ok", data);
    }

    public static <T> R<T> fail(int code, String message) {
        return new R<>(code, message, null);
    }

    public static <T> R<T> fail(String message) {
        return new R<>(ERROR, message, null);
    }
}
