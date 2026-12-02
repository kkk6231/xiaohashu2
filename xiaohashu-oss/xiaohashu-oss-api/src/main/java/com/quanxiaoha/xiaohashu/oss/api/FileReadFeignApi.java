package com.quanxiaoha.xiaohashu.oss.api;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import java.util.List;

@FeignClient(name = "xiaohashu-oss", contextId = "fileRead")
public interface FileReadFeignApi {
    @PostMapping("/file/internal/sign")
    List<String> sign(@RequestBody List<String> urls);
}
