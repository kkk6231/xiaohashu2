package com.quanxiaoha.xiaohashu.user.biz;

import com.quanxiaoha.framework.biz.context.holder.LoginUserContextHolder;
import com.quanxiaoha.xiaohashu.user.biz.domain.mapper.UserDOMapper;
import com.quanxiaoha.xiaohashu.user.biz.model.vo.UpdateUserInfoReqVO;
import com.quanxiaoha.xiaohashu.user.biz.service.impl.UserServiceImpl;
import com.github.benmanes.caffeine.cache.Cache;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserProfileCacheInvalidationTest {
    @Test void explicitEmptyIntroductionClearsItButOmittedFieldDoesNotWrite() {
        var service = new UserServiceImpl();
        var mapper = mock(UserDOMapper.class);
        RedisTemplate redis = mock(RedisTemplate.class);
        ReflectionTestUtils.setField(service, "userDOMapper", mapper);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);
        LoginUserContextHolder.setUserId(100L);
        try {
            assertTrue(service.updateUserInfo(new UpdateUserInfoReqVO()).isSuccess());
            verifyNoInteractions(mapper, redis);
            var request = new UpdateUserInfoReqVO();
            request.setIntroduction("");
            assertTrue(service.updateUserInfo(request).isSuccess());
            var updated = org.mockito.ArgumentCaptor.forClass(com.quanxiaoha.xiaohashu.user.biz.domain.dataobject.UserDO.class);
            verify(mapper).updateByPrimaryKeySelective(updated.capture());
            assertEquals("", updated.getValue().getIntroduction());
            assertNull(updated.getValue().getNickname());
            verify(redis).delete(com.quanxiaoha.xiaohashu.user.biz.constant.RedisKeyConstants.buildUserInfoKey(100L));
        } finally { LoginUserContextHolder.remove(); }
    }
    @Test void successfulProfileUpdateInvalidatesBothCaches() {
        var service = new UserServiceImpl();
        var mapper = mock(UserDOMapper.class);
        RedisTemplate redis = mock(RedisTemplate.class);
        ReflectionTestUtils.setField(service, "userDOMapper", mapper);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);
        Cache cache = (Cache) ReflectionTestUtils.getField(UserServiceImpl.class, "LOCAL_CACHE");
        cache.put(100L, new Object());
        LoginUserContextHolder.setUserId(100L);
        try {
            var request = new UpdateUserInfoReqVO();
            request.setNickname("回归昵称");
            assertTrue(service.updateUserInfo(request).isSuccess());
            verify(mapper).updateByPrimaryKeySelective(any());
            assertNull(cache.getIfPresent(100L));
            verify(redis).delete(com.quanxiaoha.xiaohashu.user.biz.constant.RedisKeyConstants.buildUserInfoKey(100L));
        } finally { LoginUserContextHolder.remove(); cache.invalidate(100L); }
    }
}
