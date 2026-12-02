package com.quanxiaoha.xiaohashu.note.biz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.quanxiaoha.xiaohashu.count.api.event.NoteInteractionEvent;
import com.quanxiaoha.xiaohashu.note.biz.consumer.NoteInteractionFactConsumer;
import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteDO;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.*;
import com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteCountEventService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.mockito.Mockito.*;

class NoteDeletedInteractionTest {
    @Test void lateInteractionIsCompensatedOnceAndDuplicatesNeverChangeDeletionSnapshot() throws Exception {
        for (boolean active : new boolean[]{true, false}) {
            var consumer = new NoteInteractionFactConsumer();
            var mapper = mock(NoteInteractionMapper.class);
            var seen = mock(NoteInteractionFactSeenMapper.class);
            var likes = mock(NoteLikeDOMapper.class);
            var collections = mock(NoteCollectionDOMapper.class);
            var events = mock(NoteCountEventService.class);
            var json = new ObjectMapper();
            ReflectionTestUtils.setField(consumer, "objectMapper", json);
            ReflectionTestUtils.setField(consumer, "noteMapper", mapper);
            ReflectionTestUtils.setField(consumer, "seenMapper", seen);
            ReflectionTestUtils.setField(consumer, "likeMapper", likes);
            ReflectionTestUtils.setField(consumer, "collectionMapper", collections);
            ReflectionTestUtils.setField(consumer, "countEvents", events);
            var note = NoteDO.builder().id(42L).creatorId(101L).status(2).build();
            when(mapper.findNoteForUpdate(42L)).thenReturn(note);
            when(seen.claim("event-1", 42L)).thenReturn(1, 0);
            var event = NoteInteractionEvent.builder().eventId("event-1").userId(100L).noteId(42L)
                    .authorId(101L).actionType("COLLECT").targetState(active).build();
            consumer.onMessage(json.writeValueAsString(event));
            consumer.onMessage(json.writeValueAsString(event));
            verify(events).append(note, "NOTE_DELETED_INTERACTION", 0L, active ? -1L : 1L);
            verify(mapper, times(1)).findNoteForUpdate(42L);
            verifyNoInteractions(likes, collections);
        }
    }

    @Test void interactionAlreadyAppliedBeforeDeletionDoesNotCompensateAgainOnRedelivery() throws Exception {
        var consumer = new NoteInteractionFactConsumer();
        var json = new ObjectMapper();
        var seen = mock(NoteInteractionFactSeenMapper.class);
        var mapper = mock(NoteInteractionMapper.class);
        var likes = mock(NoteLikeDOMapper.class);
        var events = mock(NoteCountEventService.class);
        ReflectionTestUtils.setField(consumer, "objectMapper", json);
        ReflectionTestUtils.setField(consumer, "seenMapper", seen);
        ReflectionTestUtils.setField(consumer, "noteMapper", mapper);
        ReflectionTestUtils.setField(consumer, "likeMapper", likes);
        ReflectionTestUtils.setField(consumer, "countEvents", events);
        when(seen.claim("event-2", 42L)).thenReturn(1, 0);
        when(mapper.findNoteForUpdate(42L)).thenReturn(NoteDO.builder().id(42L).creatorId(101L).status(1).build());
        var event = NoteInteractionEvent.builder().eventId("event-2").userId(100L).noteId(42L)
                .authorId(101L).actionType("LIKE").targetState(true).build();
        consumer.onMessage(json.writeValueAsString(event));
        consumer.onMessage(json.writeValueAsString(event));
        verify(likes).insertOrUpdate(any());
        verifyNoInteractions(events);
    }
}
