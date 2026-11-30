package com.forestmind.common;

import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public Result<Void> biz(BizException e, HttpServletResponse resp) {
        resp.setStatus(e.getCode() >= 400 && e.getCode() < 600 ? e.getCode() : 400);
        return Result.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public Result<Void> valid(BindException e, HttpServletResponse resp) {
        resp.setStatus(400);
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getDefaultMessage()).findFirst().orElse("参数错误");
        return Result.fail(400, msg);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public Result<Void> denied(AccessDeniedException e, HttpServletResponse resp) {
        resp.setStatus(403);
        return Result.fail(403, "权限不足");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Result<Void> tooLarge(MaxUploadSizeExceededException e, HttpServletResponse resp) {
        resp.setStatus(400);
        return Result.fail(400, "单个文件不能超过 20 MB");
    }

    @ExceptionHandler(Exception.class)
    public Result<Void> other(Exception e, HttpServletResponse resp) {
        log.error("未处理异常", e);
        resp.setStatus(500);
        return Result.fail(500, "服务器内部错误：" + e.getMessage());
    }
}
