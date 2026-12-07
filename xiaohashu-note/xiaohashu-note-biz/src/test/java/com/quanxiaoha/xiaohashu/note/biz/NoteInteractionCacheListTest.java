package com.quanxiaoha.xiaohashu.note.biz;

import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteLikeDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteCollectionDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteLikeDO;
import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteCollectionDO;
import com.quanxiaoha.xiaohashu.note.biz.model.vo.FindInteractionCursorListReqVO;
import com.quanxiaoha.xiaohashu.note.biz.model.vo.FindInteractionNoteListRspVO;
import com.quanxiaoha.xiaohashu.note.biz.service.impl.InteractionNoteListService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NoteInteractionCacheListTest {
    /** 最近列表命中不查总数；可见性仍由笔记 SQL 校验。 */
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void recentListDoesNotCount() {
        InteractionNoteListService service = new InteractionNoteListService();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ZSetOperations zset = mock(ZSetOperations.class);
        ValueOperations values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(endsWith(":ready"))).thenReturn("nonempty");
        when(redis.hasKey(anyString())).thenReturn(true);
        when(redis.opsForZSet()).thenReturn(zset);
        Set entries = new LinkedHashSet();
        entries.add(new DefaultTypedTuple<>("20", 2000.0));
        entries.add(new DefaultTypedTuple<>("10", 1000.0));
        when(zset.reverseRangeWithScores(anyString(), eq(0L), eq(199L))).thenReturn(entries);
        when(zset.reverseRange(anyString(), eq(0L), eq(199L))).thenReturn(Set.of("20", "10"));
        NoteDOMapper noteMapper = mock(NoteDOMapper.class);
        FindInteractionNoteListRspVO row = new FindInteractionNoteListRspVO();
        row.setNoteId(10L);
        when(noteMapper.selectVisibleNotesByIds(eq(1L), anyList())).thenReturn(List.of(row));
        NoteLikeDOMapper likeMapper = mock(NoteLikeDOMapper.class);
        ReflectionTestUtils.setField(service, "interactionRedisTemplate", redis);
        ReflectionTestUtils.setField(service, "noteLikeDOMapper", likeMapper);
        ReflectionTestUtils.setField(service, "noteDOMapper", noteMapper);

        FindInteractionCursorListReqVO request = new FindInteractionCursorListReqVO();
        request.setPageSize(1);
        var result = service.find(1L, request, true);
        assertEquals(1, result.getData().size());
        assertEquals(10L, result.getData().get(0).getNoteId());
        assertNotNull(result.getData().get(0).getInteractionTime());
        verify(likeMapper, never()).countVisibleNotes(anyLong());
    }

    /** 缓存未标记完整时，从事实表读取最近记录再建立缓存。 */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @SuppressWarnings({"rawtypes", "unchecked"})
    void incompleteCacheRebuildsFromDatabase(boolean liked) {
        InteractionNoteListService service = new InteractionNoteListService();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations values = mock(ValueOperations.class);
        ZSetOperations zset = mock(ZSetOperations.class);
        when(redis.hasKey(anyString())).thenReturn(false, true);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(endsWith(":ready"))).thenReturn(null, "empty");
        when(redis.opsForZSet()).thenReturn(zset);
        NoteLikeDOMapper likeMapper = mock(NoteLikeDOMapper.class);
        NoteCollectionDOMapper collectionMapper = mock(NoteCollectionDOMapper.class);
        LocalDateTime likeTime = LocalDateTime.of(2026, 12, 6, 12, 0);
        when(likeMapper.selectLikedByUserIdAndLimit(1L, 200)).thenReturn(List.of(
                NoteLikeDO.builder().noteId(10L).createTime(likeTime).build()));
        when(collectionMapper.selectCollectedByUserIdAndLimit(1L, 200)).thenReturn(List.of(
                NoteCollectionDO.builder().noteId(10L).createTime(likeTime).build()));
        ReflectionTestUtils.setField(service, "interactionRedisTemplate", redis);
        ReflectionTestUtils.setField(service, "noteLikeDOMapper", likeMapper);
        ReflectionTestUtils.setField(service, "noteCollectionDOMapper", collectionMapper);
        ReflectionTestUtils.setField(service, "noteDOMapper", mock(NoteDOMapper.class));
        service.find(1L, new FindInteractionCursorListReqVO(), liked);
        if (liked) verify(likeMapper).selectLikedByUserIdAndLimit(1L, 200);
        else verify(collectionMapper).selectCollectedByUserIdAndLimit(1L, 200);
        verify(likeMapper, never()).countVisibleNotes(anyLong());
        verify(collectionMapper, never()).countVisibleNotes(anyLong());
        var call = mockingDetails(redis).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("execute"))
                .findFirst().orElseThrow();
        Object[] arguments = (Object[]) call.getRawArguments()[2];
        String expectedScore = String.valueOf(likeTime.atZone(java.time.ZoneId.systemDefault())
                .toInstant().toEpochMilli());
        assertEquals(expectedScore, arguments[3]);
    }

    /** 游标跨过最近缓存边界时，历史查询排除缓存已有 ID。 */
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void cacheBoundaryDoesNotRepeatRows() {
        InteractionNoteListService service = new InteractionNoteListService();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ZSetOperations zset = mock(ZSetOperations.class);
        ValueOperations values = mock(ValueOperations.class);
        when(redis.hasKey(anyString())).thenReturn(true);
        when(redis.opsForZSet()).thenReturn(zset);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(endsWith(":ready"))).thenReturn("nonempty");
        Set entries = new LinkedHashSet();
        entries.add(new DefaultTypedTuple<>("20", 2000.0));
        entries.add(new DefaultTypedTuple<>("10", 1000.0));
        when(zset.reverseRangeWithScores(anyString(), eq(0L), eq(199L))).thenReturn(entries);
        NoteDOMapper noteMapper = mock(NoteDOMapper.class);
        FindInteractionNoteListRspVO first = new FindInteractionNoteListRspVO();
        first.setNoteId(20L);
        FindInteractionNoteListRspVO second = new FindInteractionNoteListRspVO();
        second.setNoteId(10L);
        when(noteMapper.selectVisibleNotesByIds(eq(1L), anyList())).thenReturn(List.of(first, second));
        NoteLikeDOMapper likeMapper = mock(NoteLikeDOMapper.class);
        FindInteractionNoteListRspVO older = new FindInteractionNoteListRspVO();
        older.setNoteId(5L);
        when(likeMapper.selectVisibleNotesExcludingIds(eq(1L), eq(List.of(20L, 10L)), eq(0L), eq(100)))
                .thenReturn(List.of(older));
        ReflectionTestUtils.setField(service, "interactionRedisTemplate", redis);
        ReflectionTestUtils.setField(service, "noteLikeDOMapper", likeMapper);
        ReflectionTestUtils.setField(service, "noteDOMapper", noteMapper);
        FindInteractionCursorListReqVO request = new FindInteractionCursorListReqVO();
        request.setPageSize(1);
        var firstPage = service.find(1L, request, true);
        assertEquals(20L, firstPage.getData().get(0).getNoteId());
        request.setCursor(firstPage.getNextCursor());
        var page = service.find(1L, request, true);
        assertEquals(10L, page.getData().get(0).getNoteId());
        assertTrue(page.isHasMore());
        request.setCursor(page.getNextCursor());
        assertEquals(5L, service.find(1L, request, true).getData().get(0).getNoteId());
    }
}
