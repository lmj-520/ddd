package org.example.trigger.http.advice;

import lombok.extern.slf4j.Slf4j;
import org.example.api.response.Response;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

/**
 * 全局异常处理
 * <p>
 * 收敛 Controller 中重复的 try-catch：业务异常取 AppException 上的 code/info，
 * 其余异常兜底为 UN_ERROR。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 业务异常，错误码由 domain 层决定
     */
    @ExceptionHandler(AppException.class)
    public Response<Void> handleAppException(AppException e) {
        log.error("业务异常 code:{} info:{}", e.getCode(), e.getInfo(), e);
        return Response.build(e.getCode(), e.getInfo());
    }

    /**
     * 参数校验异常（@RequestBody + @Valid 绑定失败）
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Response<Void> handleMethodArgumentNotValidException(MethodArgumentNotValidException e) {
        String message = firstFieldError(e.getBindingResult().getFieldErrors());
        log.error("参数校验失败 message:{}", message, e);
        return Response.build(ResponseCode.ILLEGAL_PARAMETER.getCode(), message);
    }

    /**
     * 参数绑定异常（表单/查询参数绑定失败）
     */
    @ExceptionHandler(BindException.class)
    public Response<Void> handleBindException(BindException e) {
        String message = firstFieldError(e.getBindingResult().getFieldErrors());
        log.error("参数绑定失败 message:{}", message, e);
        return Response.build(ResponseCode.ILLEGAL_PARAMETER.getCode(), message);
    }

    /**
     * 兜底异常
     */
    @ExceptionHandler(Exception.class)
    public Response<Void> handleException(Exception e) {
        log.error("系统异常", e);
        return Response.build(ResponseCode.UN_ERROR);
    }

    private String firstFieldError(List<FieldError> fieldErrors) {
        if (null == fieldErrors || fieldErrors.isEmpty()) {
            return ResponseCode.ILLEGAL_PARAMETER.getInfo();
        }
        return fieldErrors.get(0).getDefaultMessage();
    }

}
