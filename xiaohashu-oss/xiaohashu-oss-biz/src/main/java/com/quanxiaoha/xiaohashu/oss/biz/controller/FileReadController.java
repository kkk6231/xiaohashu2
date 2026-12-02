package com.quanxiaoha.xiaohashu.oss.biz.controller;

import com.aliyun.oss.OSS;
import com.quanxiaoha.xiaohashu.oss.biz.config.AliyunOSSProperties;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/** 仅供服务间调用；签名地址不写数据库，默认十分钟过期。 */
@RestController
public class FileReadController {
    @Resource private OSS aliyunOSSClient;
    @Resource private AliyunOSSProperties properties;

    @PostMapping("/file/internal/sign")
    public List<String> sign(@RequestBody List<String> urls) {
        if (urls.size() > 100) throw new IllegalArgumentException("Too many URLs");
        String endpoint = properties.getEndpoint();
        String host = endpoint.contains("://") ? URI.create(endpoint).getHost() : endpoint;
        String allowedHost = properties.getBucketName() + "." + host;
        Date expiry = Date.from(Instant.now().plusSeconds(600));
        return urls.stream().map(url -> {
            if (url == null || url.isBlank()) return url;
            URI uri = URI.create(url);
            // 不签名其他 Bucket 或外部站点，也不向它们发送请求。
            if (!allowedHost.equalsIgnoreCase(uri.getHost())) return url;
            String key = uri.getPath().substring(1);
            if (key.isBlank()) throw new IllegalArgumentException("Empty object key");
            return aliyunOSSClient.generatePresignedUrl(properties.getBucketName(), key, expiry).toString();
        }).toList();
    }
}
