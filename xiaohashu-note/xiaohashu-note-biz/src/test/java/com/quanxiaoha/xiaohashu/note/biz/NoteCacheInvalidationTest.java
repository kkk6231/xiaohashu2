package com.quanxiaoha.xiaohashu.note.biz;

import com.github.benmanes.caffeine.cache.Cache;
import com.quanxiaoha.xiaohashu.note.biz.constant.MQConstants;
import com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteServiceImpl;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.messaging.Message;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NoteCacheInvalidationTest {
    private NoteServiceImpl service;
    private RedisTemplate<String, String> redis;
    private RocketMQTemplate mq;
    private Cache<Long, String> local;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        service = new NoteServiceImpl();
        redis = mock(RedisTemplate.class);
        mq = mock(RocketMQTemplate.class);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);
        ReflectionTestUtils.setField(service, "rocketMQTemplate", mq);
        local = (Cache<Long, String>) ReflectionTestUtils.getField(service, "LOCAL_CACHE");
        local.put(10L, "old");
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.clearSynchronization();
        local.invalidateAll();
    }

    private void commit() {
        ReflectionTestUtils.invokeMethod(service, "invalidateDetailAfterCommit", 10L);
        verifyNoInteractions(redis, mq);
        assertEquals("old", local.getIfPresent(10L));
        assertDoesNotThrow(() -> TransactionSynchronizationManager.getSynchronizations().get(0).afterCommit());
        assertNull(local.getIfPresent(10L));
    }

    @Test
    void commitDeletesRedisThenBroadcasts() {
        var sent = new SendResult();
        sent.setSendStatus(SendStatus.SEND_OK);
        when(mq.syncSend(eq(MQConstants.TOPIC_DELETE_NOTE_LOCAL_CACHE), any(Message.class), eq(3000L)))
                .thenReturn(sent);
        commit();
        var order = inOrder(redis, mq);
        order.verify(redis).delete("note:detail:10");
        var message = org.mockito.ArgumentCaptor.forClass(Message.class);
        order.verify(mq).syncSend(eq(MQConstants.TOPIC_DELETE_NOTE_LOCAL_CACHE), message.capture(), eq(3000L));
        assertEquals(10L, message.getValue().getPayload());
    }

    @Test
    void redisFailureStillAttemptsBroadcast() {
        when(redis.delete("note:detail:10")).thenThrow(new IllegalStateException("redis unavailable"));
        commit();
        verify(mq).syncSend(eq(MQConstants.TOPIC_DELETE_NOTE_LOCAL_CACHE), any(Message.class), eq(3000L));
    }

    @Test
    void mqFailureDoesNotEscapeAfterCommit() {
        when(mq.syncSend(anyString(), any(Message.class), anyLong()))
                .thenThrow(new IllegalStateException("mq unavailable"));
        commit();
        verify(redis).delete("note:detail:10");
    }

    @Test
    void unconfirmedSendDoesNotEscapeAfterCommit() {
        var sent = new SendResult();
        sent.setSendStatus(SendStatus.FLUSH_DISK_TIMEOUT);
        when(mq.syncSend(anyString(), any(Message.class), anyLong())).thenReturn(sent);
        commit();
    }

    @Test
    void broadcastConsumerInvalidatesLocalCache() {
        var consumer = new com.quanxiaoha.xiaohashu.note.biz.consumer.DeleteNoteLocalCacheConsumer();
        ReflectionTestUtils.setField(consumer, "noteService", service);
        consumer.onMessage("10");
        assertNull(local.getIfPresent(10L));
        verifyNoInteractions(redis, mq);
    }
}
