package com.forestmind.common;

import lombok.Getter;

/** 业务异常，由全局异常处理器转为统一返回结构 */
@Getter
public class BizException extends RuntimeException {
    private final int code;
    public BizException(String msg) { this(400, msg); }
    public BizException(int code, String msg) { super(msg); this.code = code; }

    public static BizException notFound(String what) { return new BizException(404, what + "不存在"); }
    public static BizException forbidden() { return new BizException(403, "无权访问该资源"); }
}
