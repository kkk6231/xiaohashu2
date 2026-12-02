package com.quanxiaoha.xiaohashu.note.biz;

import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteLikeDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.rpc.CountRpcService;
import com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteCardStateService;
import com.quanxiaoha.xiaohashu.count.api.dto.NoteCountDTO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NoteCardStateTest {
    @Test void separatesViewerStateAndDoesNotInventZeroWhenCountIsUnavailable() {
        var service = new NoteCardStateService();
        var interactions = mock(com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteInteractionPublisher.class);
        var counts = mock(CountRpcService.class);
        ReflectionTestUtils.setField(service, "interactions", interactions);
        ReflectionTestUtils.setField(service, "counts", counts);
        when(interactions.isActive(101L, 42L, true)).thenReturn(true);
        when(counts.findNote(42L)).thenReturn(new NoteCountDTO(42L, 3L, 0L));
        var viewer = service.find(42L, 101L);
        assertTrue(viewer.liked());
        assertEquals(3L, viewer.likeTotal());
        assertTrue(viewer.countsAvailable());
        var anonymous = service.find(42L, null);
        assertFalse(anonymous.liked());
        verify(interactions, times(1)).isActive(anyLong(), anyLong(), anyBoolean());
        when(counts.findNote(42L)).thenThrow(new IllegalStateException("unavailable"));
        var unavailable = service.find(42L, 101L);
        assertTrue(unavailable.liked());
        assertNull(unavailable.likeTotal());
        assertFalse(unavailable.countsAvailable());
    }
}
