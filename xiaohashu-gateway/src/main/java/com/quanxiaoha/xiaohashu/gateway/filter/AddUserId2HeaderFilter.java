package com.quanxiaoha.xiaohashu.gateway.filter;

import com.quanxiaoha.framework.common.constant.GlobalConstants;
import com.quanxiaoha.xiaohashu.gateway.auth.SaTokenConfigure;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import reactor.core.publisher.Mono;

/**
 * @author: 犬小哈
 * @date: 2024/4/9 15:52
 * @version: v1.0.0
 * @description: 转发请求时，将用户 ID 添加到 Header 请求头中，透传给下游服务
 **/
@Component
@Slf4j
public class AddUserId2HeaderFilter implements GlobalFilter {

    /**
     * 删除客户端传入的用户 ID，并在登录状态有效时写入网关确认的用户 ID。
     *
     * @param exchange 当前请求上下文
     * @param chain 网关过滤器链
     * @return 后续过滤器执行结果
     */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // 登录用户 ID 由认证过滤器保存，不依赖当前线程中的登录上下文。
        final Long loginUserId = exchange.getAttribute(SaTokenConfigure.AUTHENTICATED_USER_ID_ATTRIBUTE);
        ServerHttpRequest.Builder requestBuilder = exchange.getRequest().mutate();
        requestBuilder.headers(new java.util.function.Consumer<HttpHeaders>() {
            @Override
            public void accept(HttpHeaders requestHeaders) {
                // 先删除客户端伪造的用户 ID，再写入认证得到的真实用户 ID。
                requestHeaders.remove(GlobalConstants.USER_ID);
                if (loginUserId != null) {
                    requestHeaders.set(GlobalConstants.USER_ID, String.valueOf(loginUserId));
                }
            }
        });
        ServerHttpRequest forwardedRequest = requestBuilder.build();
        ServerWebExchange newExchange = exchange.mutate().request(forwardedRequest).build();
        return chain.filter(newExchange);
    }

}
