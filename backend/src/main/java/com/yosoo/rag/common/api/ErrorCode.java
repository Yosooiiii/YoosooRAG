package com.yosoo.rag.common.api;

import lombok.Getter;

/**
 * 统一业务错误码枚举
 */
@Getter
public enum ErrorCode {

    SUCCESS(200, "操作成功"),
    BAD_REQUEST(400, "请求参数校验失败"),
    UNAUTHORIZED(401, "未登录或登录令牌已失效"),
    FORBIDDEN(403, "当前角色或部门无权执行该操作"),
    NOT_FOUND(404, "目标资源不存在"),
    DUPLICATE_SUBMIT(409, "请勿重复提交"),
    TOO_MANY_REQUESTS(429, "请求过于频繁，请稍后再试"),
    INTERNAL_ERROR(500, "服务器内部异常，请稍后重试"),

    AUTH_INVALID_CREDENTIALS(1001, "用户名或密码错误"),
    AUTH_USER_DISABLED(1002, "账号已被禁用"),
    AUTH_ACCOUNT_LOCKED(1003, "账号因多次登录失败已临时锁定"),
    RAG_DOC_PARSE_FAILED(2001, "文档解析或切片失败"),
    RAG_VECTOR_UNAVAILABLE(2002, "向量检索引擎暂不可用"),
    OA_ORDER_NOT_FOUND(3001, "审批单据不存在"),
    OA_TASK_NOT_FOUND(3002, "待办审批任务不存在或已被处理"),
    FILE_INVALID(4001, "文件格式或大小不符合安全策略");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
