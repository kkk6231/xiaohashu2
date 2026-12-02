package com.quanxiaoha.xiaohashu.user.biz;

import com.quanxiaoha.framework.common.util.JsonUtils;
import com.quanxiaoha.xiaohashu.user.biz.domain.dataobject.UserDO;
import com.quanxiaoha.xiaohashu.user.biz.domain.mapper.UserDOMapper;
import com.quanxiaoha.xiaohashu.user.biz.service.impl.UserServiceImpl;
import com.quanxiaoha.xiaohashu.user.dto.req.FindUsersByIdsReqDTO;
import com.quanxiaoha.xiaohashu.user.dto.resp.FindUserByIdRspDTO;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class UserBatchCacheMergeTest {
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void mergesOneCacheHitWithOneDatabaseResult() {
        var service = new UserServiceImpl();
        var mapper = mock(UserDOMapper.class);
        RedisTemplate redis = mock(RedisTemplate.class);
        ValueOperations values = mock(ValueOperations.class);
        var executor = mock(ThreadPoolTaskExecutor.class);
        ReflectionTestUtils.setField(service, "userDOMapper", mapper);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);
        ReflectionTestUtils.setField(service, "threadPoolTaskExecutor", executor);
        when(redis.opsForValue()).thenReturn(values);
        var cached = FindUserByIdRspDTO.builder().id(1L).nickName("cached").build();
        when(values.multiGet(anyList())).thenReturn(Arrays.asList(JsonUtils.toJsonString(cached), null));
        when(mapper.selectByIds(List.of(2L))).thenReturn(List.of(UserDO.builder().id(2L).nickname("database").build()));

        var request = new FindUsersByIdsReqDTO();
        request.setIds(List.of(1L, 2L));
        var response = service.findByIds(request);

        assertTrue(response.isSuccess());
        assertEquals(List.of(1L, 2L), response.getData().stream().map(FindUserByIdRspDTO::getId).toList());
        assertEquals("cached", response.getData().get(0).getNickName());
        assertEquals("database", response.getData().get(1).getNickName());
        verify(mapper).selectByIds(List.of(2L));
    }
}
