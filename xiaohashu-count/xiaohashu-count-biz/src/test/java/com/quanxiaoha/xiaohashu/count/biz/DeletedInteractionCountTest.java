package com.quanxiaoha.xiaohashu.count.biz;

import com.quanxiaoha.xiaohashu.count.api.event.NoteCountEvent;
import com.quanxiaoha.xiaohashu.count.biz.consumer.CountEventBatchConsumer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeletedInteractionCountTest {
    @Test void lateCompensationCancelsOriginalDeltaWithoutChangingWorks() {
        var event = NoteCountEvent.builder().eventId(7L).noteId(42L).authorId(101L)
                .eventType("NOTE_DELETED_INTERACTION").occurredAt("2026-12-02T17:00:00")
                .removedCollectTotal(-1L).build();
        var changes = CountEventBatchConsumer.noteChanges(event);
        assertEquals(1, changes.size());
        assertEquals(-1L, changes.get(0).getDeltas().get("collectsReceivedTotal"));
        assertFalse(changes.get(0).getDeltas().containsKey("worksTotal"));
        event.setRemovedCollectTotal(1L);
        assertEquals(1L, CountEventBatchConsumer.noteChanges(event).get(0).getDeltas().get("collectsReceivedTotal"));
        event.setRemovedCollectTotal(2L);
        assertThrows(IllegalArgumentException.class, () -> CountEventBatchConsumer.noteChanges(event));
    }
}
