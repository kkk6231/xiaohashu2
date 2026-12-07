package com.quanxiaoha.xiaohashu.count.biz;

import com.quanxiaoha.xiaohashu.count.api.event.NoteCountEvent;
import com.quanxiaoha.xiaohashu.count.biz.consumer.CountEventBatchConsumer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeletedInteractionCountTest {
    @Test void unsupportedCompensationEventIsRejected() {
        var event = NoteCountEvent.builder().eventId(7L).noteId(42L).authorId(101L)
                .eventType("NOTE_DELETED_INTERACTION").occurredAt("2026-12-02T17:00:00")
                .removedCollectTotal(-1L).build();
        assertThrows(IllegalArgumentException.class, () -> CountEventBatchConsumer.noteChanges(event));
    }
}
