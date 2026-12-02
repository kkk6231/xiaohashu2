package com.quanxiaoha.xiaohashu.count.biz.controller;

import jakarta.validation.ConstraintViolationException;
import com.quanxiaoha.xiaohashu.count.biz.exception.CountQueryParameterException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.HashMap;

/** 只转换请求参数校验错误；存储和消息处理故障仍按服务错误返回。 */
@RestControllerAdvice(assignableTypes = CountController.class)
public class CountRequestExceptionHandler {
    @ExceptionHandler({CountQueryParameterException.class, ConstraintViolationException.class})
    public ResponseEntity<Map<String, Object>> invalidRequest(Exception exception) {
        // 参数错误属于客户端错误，返回 400，方便调用方区分服务故障。
        String errorMessage = exception.getMessage();
        if (errorMessage == null) {
            errorMessage = "计数请求参数不合法";
        }
        Map<String, Object> responseBody = new HashMap<>();
        responseBody.put("success", false);
        responseBody.put("errorCode", "COUNT-10001");
        responseBody.put("message", errorMessage);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(responseBody);
    }
}
