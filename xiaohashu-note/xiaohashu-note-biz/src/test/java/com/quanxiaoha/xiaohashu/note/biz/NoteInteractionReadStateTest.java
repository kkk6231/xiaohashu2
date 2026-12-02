package com.quanxiaoha.xiaohashu.note.biz;

import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteLikeDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteCollectionDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteInteractionPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NoteInteractionReadStateTest {
    @Test void acceptedPendingStateOverridesLaggingFactsAndExpiredStateFallsBack() {
        var publisher = new NoteInteractionPublisher();
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        var likes = mock(NoteLikeDOMapper.class);
        var collections = mock(NoteCollectionDOMapper.class);
        when(redis.opsForValue()).thenReturn(values);
        ReflectionTestUtils.setField(publisher, "redisTemplate", redis);
        ReflectionTestUtils.setField(publisher, "likeMapper", likes);
        ReflectionTestUtils.setField(publisher, "collectionMapper", collections);
        when(values.get(anyString())).thenReturn("accepted-event:1");
        assertTrue(publisher.isActive(100L, 42L, true));
        assertTrue(publisher.isActive(100L, 42L, false));
        verifyNoInteractions(likes, collections);
        when(values.get(anyString())).thenReturn("accepted-revoke:0");
        assertFalse(publisher.isActive(100L, 42L, true));
        assertFalse(publisher.isActive(100L, 42L, false));
        verifyNoInteractions(likes, collections);
        when(values.get(anyString())).thenReturn(null);
        when(likes.selectCountByUserIdAndNoteId(100L, 42L)).thenReturn(1);
        assertTrue(publisher.isActive(100L, 42L, true));
        assertFalse(publisher.isActive(100L, 42L, false));
        verify(likes).selectCountByUserIdAndNoteId(100L, 42L);
        verify(collections).selectCountByUserIdAndNoteId(100L, 42L);
    }
}
