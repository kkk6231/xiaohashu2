package com.quanxiaoha.xiaohashu.note.biz;

import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteEventOutboxDO;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteEventOutboxMapper;
import com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteOutboxPublisher;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NoteOutboxReliabilityTest {
    @Test
    void failedCountEventIsRetriedByNextScanWithoutChangingPayload() {
        var mapper = mock(NoteEventOutboxMapper.class);
        var mq = mock(RocketMQTemplate.class);
        var publisher = new NoteOutboxPublisher();
        ReflectionTestUtils.setField(publisher, "outboxMapper", mapper);
        ReflectionTestUtils.setField(publisher, "rocketMQTemplate", mq);
        var row = NoteEventOutboxDO.builder().id(10L).noteId(20L)
                .eventType("NOTE_DELETED").payload("{\"eventId\":10}").build();
        when(mapper.candidates()).thenReturn(List.of(row));
        when(mapper.claim(eq(10L), anyString())).thenReturn(1);
        var result = new SendResult();
        result.setSendStatus(SendStatus.SEND_OK);
        when(mq.syncSend(anyString(), any(org.springframework.messaging.Message.class), eq(3000L)))
                .thenThrow(new IllegalStateException("broker unavailable")).thenReturn(result);
        assertDoesNotThrow(publisher::scan);
        verify(mapper).failed(eq(10L), anyString());
        verify(mapper, never()).sent(anyLong(), anyString());
        assertDoesNotThrow(publisher::scan);
        verify(mapper).sent(eq(10L), anyString());
        assertEquals("{\"eventId\":10}", row.getPayload());
    }
}
