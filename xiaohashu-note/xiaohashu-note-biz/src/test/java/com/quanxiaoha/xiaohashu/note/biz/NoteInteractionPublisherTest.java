package com.quanxiaoha.xiaohashu.note.biz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.quanxiaoha.framework.biz.context.holder.LoginUserContextHolder;
import com.quanxiaoha.xiaohashu.count.api.event.NoteInteractionEvent;
import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteDO;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteLikeDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteInteractionPublisher;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.messaging.Message;
import org.springframework.test.util.ReflectionTestUtils;
import com.quanxiaoha.xiaohashu.note.biz.enums.ResponseCodeEnum;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NoteInteractionPublisherTest {
    /** 清除登录态，避免影响其他测试。 */
    @AfterEach
    void cleanup() { LoginUserContextHolder.remove(); }

    /** 首次点赞使用服务端事件 ID，并向用户顺序队列同步发送。 */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void firstLikeCreatesEventAndSendsInUserOrder() throws Exception {
        NoteInteractionPublisher publisher = new NoteInteractionPublisher();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any()))
                .thenReturn(1L);
        org.springframework.data.redis.core.ValueOperations valueOperations = mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOperations);
        NoteDOMapper noteMapper = mock(NoteDOMapper.class);
        NoteDO note = NoteDO.builder().id(2L).creatorId(3L).status(1).visible(0).build();
        when(noteMapper.selectByPrimaryKey(2L)).thenReturn(note);
        NoteLikeDOMapper likeMapper = mock(NoteLikeDOMapper.class);
        when(likeMapper.selectCountByUserIdAndNoteId(1L, 2L)).thenReturn(0);
        RocketMQTemplate rocketMQ = mock(RocketMQTemplate.class);
        SendResult result = mock(SendResult.class);
        when(result.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        when(rocketMQ.syncSendOrderly(eq(NoteInteractionEvent.TOPIC), any(Message.class), eq("1")))
                .thenReturn(result);
        ReflectionTestUtils.setField(publisher, "redisTemplate", redis);
        ReflectionTestUtils.setField(publisher, "noteMapper", noteMapper);
        ReflectionTestUtils.setField(publisher, "likeMapper", likeMapper);
        ReflectionTestUtils.setField(publisher, "rocketMQTemplate", rocketMQ);
        LoginUserContextHolder.setUserId(1L);
        publisher.submit(2L, "LIKE", true);
        var capture = org.mockito.ArgumentCaptor.forClass(Message.class);
        verify(rocketMQ).syncSendOrderly(eq(NoteInteractionEvent.TOPIC), capture.capture(), eq("1"));
        NoteInteractionEvent event = new ObjectMapper().readValue((String) capture.getValue().getPayload(), NoteInteractionEvent.class);
        assertNotNull(event.getEventId());
        assertEquals(2L, event.getNoteId());
        assertEquals(3L, event.getAuthorId());
        assertTrue(event.getTargetState());
        assertDoesNotThrow(() -> java.time.LocalDateTime.parse(event.getOccurredAt()));
        when(result.getSendStatus()).thenReturn(SendStatus.FLUSH_DISK_TIMEOUT);
        var uncertain = assertThrows(com.quanxiaoha.framework.common.exception.BizException.class,
                () -> publisher.submit(2L, "LIKE", true));
        assertEquals(ResponseCodeEnum.NOTE_INTERACTION_RESULT_UNKNOWN.getErrorCode(), uncertain.getErrorCode());
    }
    /** Broker 明确拒绝时恢复缓存；发送超时时保留缓存并报告结果未知。 */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void invalidatesOnlyForDefiniteBrokerRejection() {
        NoteInteractionPublisher publisher = new NoteInteractionPublisher();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any()))
                .thenReturn(1L);
        org.springframework.data.redis.core.ValueOperations valueOperations = mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOperations);
        when(redis.opsForValue().get(anyString())).thenReturn("initial:1");
        NoteDOMapper noteMapper = mock(NoteDOMapper.class);
        when(noteMapper.selectByPrimaryKey(2L)).thenReturn(
                NoteDO.builder().id(2L).creatorId(3L).status(1).visible(0).build());
        RocketMQTemplate rocketMQ = mock(RocketMQTemplate.class);
        ReflectionTestUtils.setField(publisher, "redisTemplate", redis);
        ReflectionTestUtils.setField(publisher, "noteMapper", noteMapper);
        ReflectionTestUtils.setField(publisher, "rocketMQTemplate", rocketMQ);
        LoginUserContextHolder.setUserId(1L);
        org.springframework.messaging.MessagingException rejected = new org.springframework.messaging.MessagingException(
                "rejected", new org.apache.rocketmq.client.exception.MQBrokerException(
                org.apache.rocketmq.common.protocol.ResponseCode.NO_PERMISSION, "no permission"));
        when(rocketMQ.syncSendOrderly(eq(NoteInteractionEvent.TOPIC), any(Message.class), eq("1")))
                .thenThrow(rejected).thenThrow(new org.springframework.messaging.MessagingException("timeout"))
                .thenThrow(new org.springframework.messaging.MessagingException("no route",
                        new org.apache.rocketmq.client.exception.MQClientException("No route info for this topic, test", null)));
        assertEquals(ResponseCodeEnum.NOTE_INTERACTION_SEND_FAIL.getErrorCode(),
                assertThrows(com.quanxiaoha.framework.common.exception.BizException.class,
                        () -> publisher.submit(2L, "LIKE", false)).getErrorCode());
        long scriptsAfterReject = mockingDetails(redis).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("execute")).count();
        assertEquals(2L, scriptsAfterReject);
        var uncertain = assertThrows(com.quanxiaoha.framework.common.exception.BizException.class,
                () -> publisher.submit(2L, "LIKE", false));
        assertEquals(ResponseCodeEnum.NOTE_INTERACTION_RESULT_UNKNOWN.getErrorCode(), uncertain.getErrorCode());
        long scriptsAfterTimeout = mockingDetails(redis).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("execute")).count();
        assertEquals(3L, scriptsAfterTimeout);
        assertEquals(ResponseCodeEnum.NOTE_INTERACTION_SEND_FAIL.getErrorCode(),
                assertThrows(com.quanxiaoha.framework.common.exception.BizException.class,
                        () -> publisher.submit(2L, "LIKE", false)).getErrorCode());
        long scriptsAfterNoRoute = mockingDetails(redis).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("execute")).count();
        assertEquals(5L, scriptsAfterNoRoute);
    }
    /** 数据库尚未追上取消事件时，短期目标状态允许再次点赞。 */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void pendingUnlikeOverridesStaleDatabase() {
        NoteInteractionPublisher publisher = new NoteInteractionPublisher();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        org.springframework.data.redis.core.ValueOperations values = mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any()))
                .thenReturn(1L);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenReturn("previous-event:0");
        NoteDOMapper noteMapper = mock(NoteDOMapper.class);
        when(noteMapper.selectByPrimaryKey(2L)).thenReturn(
                NoteDO.builder().id(2L).creatorId(3L).status(1).visible(0).build());
        NoteLikeDOMapper likeMapper = mock(NoteLikeDOMapper.class);
        RocketMQTemplate rocketMQ = mock(RocketMQTemplate.class);
        SendResult result = mock(SendResult.class);
        when(result.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        when(rocketMQ.syncSendOrderly(eq(NoteInteractionEvent.TOPIC), any(Message.class), eq("1"))).thenReturn(result);
        ReflectionTestUtils.setField(publisher, "redisTemplate", redis);
        ReflectionTestUtils.setField(publisher, "noteMapper", noteMapper);
        ReflectionTestUtils.setField(publisher, "likeMapper", likeMapper);
        ReflectionTestUtils.setField(publisher, "rocketMQTemplate", rocketMQ);
        LoginUserContextHolder.setUserId(1L);
        publisher.submit(2L, "LIKE", true);
        verify(likeMapper, never()).selectCountByUserIdAndNoteId(anyLong(), anyLong());
        verify(rocketMQ).syncSendOrderly(eq(NoteInteractionEvent.TOPIC), any(Message.class), eq("1"));
    }

    /** Redis 部分写入失败时不发送 MQ，并按版本尝试清理缓存。 */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void cacheFailureDoesNotSendMessage() {
        NoteInteractionPublisher publisher = new NoteInteractionPublisher();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        org.springframework.data.redis.core.ValueOperations values = mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any()))
                .thenReturn(1L);
        when(redis.opsForValue()).thenReturn(values);
        when(redis.opsForValue().get(anyString())).thenReturn("initial:1");
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(),
                anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new IllegalStateException("redis failure"));
        NoteDOMapper noteMapper = mock(NoteDOMapper.class);
        when(noteMapper.selectByPrimaryKey(2L)).thenReturn(
                NoteDO.builder().id(2L).creatorId(3L).status(1).visible(0).build());
        RocketMQTemplate rocketMQ = mock(RocketMQTemplate.class);
        ReflectionTestUtils.setField(publisher, "redisTemplate", redis);
        ReflectionTestUtils.setField(publisher, "noteMapper", noteMapper);
        ReflectionTestUtils.setField(publisher, "rocketMQTemplate", rocketMQ);
        LoginUserContextHolder.setUserId(1L);
        assertThrows(IllegalStateException.class, () -> publisher.submit(2L, "LIKE", false));
        verifyNoInteractions(rocketMQ);
    }
    /** 数据库仍未更新时，点赞、取消、再点赞均按最近目标状态发送。 */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void rapidLikeUnlikeLikeUsesPendingState() throws Exception {
        NoteInteractionPublisher publisher = new NoteInteractionPublisher();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        org.springframework.data.redis.core.ValueOperations values = mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any()))
                .thenReturn(1L);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenReturn(null, "first:1", "second:0");
        NoteDOMapper noteMapper = mock(NoteDOMapper.class);
        when(noteMapper.selectByPrimaryKey(2L)).thenReturn(
                NoteDO.builder().id(2L).creatorId(3L).status(1).visible(0).build());
        NoteLikeDOMapper likeMapper = mock(NoteLikeDOMapper.class);
        RocketMQTemplate rocketMQ = mock(RocketMQTemplate.class);
        SendResult result = mock(SendResult.class);
        when(result.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        when(rocketMQ.syncSendOrderly(eq(NoteInteractionEvent.TOPIC), any(Message.class), eq("1"))).thenReturn(result);
        ReflectionTestUtils.setField(publisher, "redisTemplate", redis);
        ReflectionTestUtils.setField(publisher, "noteMapper", noteMapper);
        ReflectionTestUtils.setField(publisher, "likeMapper", likeMapper);
        ReflectionTestUtils.setField(publisher, "rocketMQTemplate", rocketMQ);
        LoginUserContextHolder.setUserId(1L);
        publisher.submit(2L, "LIKE", true);
        publisher.submit(2L, "LIKE", false);
        publisher.submit(2L, "LIKE", true);
        var capture = org.mockito.ArgumentCaptor.forClass(Message.class);
        verify(rocketMQ, times(3)).syncSendOrderly(eq(NoteInteractionEvent.TOPIC), capture.capture(), eq("1"));
        ObjectMapper mapper = new ObjectMapper();
        assertTrue(mapper.readValue((String) capture.getAllValues().get(0).getPayload(), NoteInteractionEvent.class).getTargetState());
        assertFalse(mapper.readValue((String) capture.getAllValues().get(1).getPayload(), NoteInteractionEvent.class).getTargetState());
        assertTrue(mapper.readValue((String) capture.getAllValues().get(2).getPayload(), NoteInteractionEvent.class).getTargetState());
    }
    /** 列表脚本执行失败时，尝试失效本次缓存且不发送消息。 */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void listWriteFailureInvalidatesCache() {
        NoteInteractionPublisher publisher = new NoteInteractionPublisher();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        org.springframework.data.redis.core.ValueOperations values = mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any()))
                .thenReturn(1L);
        when(redis.opsForValue()).thenReturn(values);
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(),
                anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new IllegalStateException("list write failure"));
        NoteDOMapper noteMapper = mock(NoteDOMapper.class);
        when(noteMapper.selectByPrimaryKey(2L)).thenReturn(
                NoteDO.builder().id(2L).creatorId(3L).status(1).visible(0).build());
        NoteLikeDOMapper likeMapper = mock(NoteLikeDOMapper.class);
        RocketMQTemplate rocketMQ = mock(RocketMQTemplate.class);
        ReflectionTestUtils.setField(publisher, "redisTemplate", redis);
        ReflectionTestUtils.setField(publisher, "noteMapper", noteMapper);
        ReflectionTestUtils.setField(publisher, "likeMapper", likeMapper);
        ReflectionTestUtils.setField(publisher, "rocketMQTemplate", rocketMQ);
        LoginUserContextHolder.setUserId(1L);
        assertThrows(IllegalStateException.class, () -> publisher.submit(2L, "LIKE", true));
        verifyNoInteractions(rocketMQ);
        // 列表写入失败后执行条件失效，共两次脚本调用。
        long scriptCalls = mockingDetails(redis).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("execute")).count();
        assertEquals(2L, scriptCalls);
    }
    /** 明确失败时把上一次短期目标状态传入条件失效脚本。 */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void rejectionPreservesPreviousPendingState() {
        NoteInteractionPublisher publisher = new NoteInteractionPublisher();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        org.springframework.data.redis.core.ValueOperations values = mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenReturn("previous:1");
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(),
                anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(1L);
        NoteDOMapper noteMapper = mock(NoteDOMapper.class);
        when(noteMapper.selectByPrimaryKey(2L)).thenReturn(
                NoteDO.builder().id(2L).creatorId(3L).status(1).visible(0).build());
        RocketMQTemplate rocketMQ = mock(RocketMQTemplate.class);
        when(rocketMQ.syncSendOrderly(eq(NoteInteractionEvent.TOPIC), any(Message.class), eq("1")))
                .thenThrow(new org.springframework.messaging.MessagingException("rejected",
                        new org.apache.rocketmq.client.exception.MQBrokerException(
                                org.apache.rocketmq.common.protocol.ResponseCode.NO_PERMISSION, "denied")));
        ReflectionTestUtils.setField(publisher, "redisTemplate", redis);
        ReflectionTestUtils.setField(publisher, "noteMapper", noteMapper);
        ReflectionTestUtils.setField(publisher, "rocketMQTemplate", rocketMQ);
        LoginUserContextHolder.setUserId(1L);
        assertEquals(ResponseCodeEnum.NOTE_INTERACTION_SEND_FAIL.getErrorCode(),
                assertThrows(com.quanxiaoha.framework.common.exception.BizException.class,
                        () -> publisher.submit(2L, "LIKE", false)).getErrorCode());
        verify(redis).execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(),
                anyString(), eq("previous:1"), eq("60"), eq("2"), eq("86400"));
    }

    /** 最近列表未命中时以数据库事实为准，历史点赞和收藏都不能被误判为不存在。 */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"LIKE", "COLLECT"})
    @SuppressWarnings({"unchecked", "rawtypes"})
    void cacheMissChecksExistingInteractionInDatabase(String action) {
        NoteInteractionPublisher publisher = new NoteInteractionPublisher();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ZSetOperations recentInteractions = mock(ZSetOperations.class);
        org.springframework.data.redis.core.ValueOperations pendingStates = mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.opsForZSet()).thenReturn(recentInteractions);
        when(recentInteractions.score(anyString(), any(Object.class))).thenReturn(null);
        when(redis.opsForValue()).thenReturn(pendingStates);
        NoteDOMapper noteMapper = mock(NoteDOMapper.class);
        when(noteMapper.selectByPrimaryKey(2L)).thenReturn(
                NoteDO.builder().id(2L).creatorId(3L).status(1).visible(0).build());
        NoteLikeDOMapper likeMapper = mock(NoteLikeDOMapper.class);
        var collectionMapper = mock(com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteCollectionDOMapper.class);
        when(likeMapper.selectCountByUserIdAndNoteId(1L, 2L)).thenReturn(1);
        when(collectionMapper.selectCountByUserIdAndNoteId(1L, 2L)).thenReturn(1);
        RocketMQTemplate rocketMQ = mock(RocketMQTemplate.class);
        ReflectionTestUtils.setField(publisher, "redisTemplate", redis);
        ReflectionTestUtils.setField(publisher, "noteMapper", noteMapper);
        ReflectionTestUtils.setField(publisher, "likeMapper", likeMapper);
        ReflectionTestUtils.setField(publisher, "collectionMapper", collectionMapper);
        ReflectionTestUtils.setField(publisher, "rocketMQTemplate", rocketMQ);
        LoginUserContextHolder.setUserId(1L);
        assertThrows(com.quanxiaoha.framework.common.exception.BizException.class,
                () -> publisher.submit(2L, action, true));
        if ("LIKE".equals(action)) {
            verify(likeMapper).selectCountByUserIdAndNoteId(1L, 2L);
            verifyNoInteractions(collectionMapper);
        } else {
            verify(collectionMapper).selectCountByUserIdAndNoteId(1L, 2L);
            verifyNoInteractions(likeMapper);
        }
        verify(likeMapper, never()).selectByUserId(anyLong());
        verify(collectionMapper, never()).selectByUserId(anyLong());
        verifyNoInteractions(rocketMQ);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"LIKE,true", "LIKE,false", "COLLECT,true", "COLLECT,false"})
    @SuppressWarnings({"unchecked", "rawtypes"})
    void simultaneousRequestsPublishOneTransition(String action, boolean target) throws Exception {
        var publisher = new NoteInteractionPublisher();
        var redis = mock(StringRedisTemplate.class);
        var values = mock(org.springframework.data.redis.core.ValueOperations.class);
        var zset = mock(ZSetOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(redis.opsForZSet()).thenReturn(zset);
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any()))
                .thenReturn(1L);
        when(redis.hasKey(anyString())).thenReturn(true);
        when(zset.score(anyString(), any(Object.class))).thenReturn(null);
        var allRead = new java.util.concurrent.CyclicBarrier(50);
        var pending = new java.util.concurrent.atomic.AtomicReference<>(target ? null : "seed:1");
        String port = System.getenv("NOTE_TEST_REDIS_PORT");
        var factory = port == null ? null :
                new org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory(
                        "127.0.0.1", Integer.parseInt(port));
        if (factory != null) factory.afterPropertiesSet();
        var liveRedis = factory == null ? null : new StringRedisTemplate(factory);
        var keys = interactionTestKeys(action);
        if (liveRedis != null) {
            liveRedis.delete(keys);
            if (!target) liveRedis.opsForValue().set(keys.get(2), pending.get());
        }
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        when(values.get(argThat(key -> key.toString().contains(":pending:")))).thenAnswer(call -> {
            String snapshot = liveRedis == null ? pending.get()
                    : liveRedis.opsForValue().get(keys.get(2));
            if (reads.incrementAndGet() <= 50) {
                allRead.await(10, java.util.concurrent.TimeUnit.SECONDS);
            }
            return snapshot;
        });
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any()))
                .thenAnswer(call -> {
                    Object[] args = (Object[]) call.getRawArguments()[2];
                    if (liveRedis != null) {
                        return liveRedis.execute(call.getArgument(0), call.getArgument(1), args);
                    }
                    String expected = (String) args[args.length - 1];
                    synchronized (pending) {
                        if (!expected.equals(java.util.Objects.toString(pending.get(), ""))) return 0L;
                        pending.set(args[target ? 4 : 1] + (target ? ":1" : ":0"));
                        return 1L;
                    }
                });
        var notes = mock(NoteDOMapper.class);
        when(notes.selectByPrimaryKey(2L)).thenReturn(
                NoteDO.builder().id(2L).creatorId(3L).status(1).visible(0).build());
        var rocket = mock(RocketMQTemplate.class);
        var accepted = new SendResult();
        accepted.setSendStatus(SendStatus.SEND_OK);
        when(rocket.syncSendOrderly(anyString(), any(Message.class), anyString())).thenReturn(accepted);
        ReflectionTestUtils.setField(publisher, "redisTemplate", redis);
        ReflectionTestUtils.setField(publisher, "noteMapper", notes);
        ReflectionTestUtils.setField(publisher, "likeMapper", mock(NoteLikeDOMapper.class));
        ReflectionTestUtils.setField(publisher, "collectionMapper",
                mock(com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteCollectionDOMapper.class));
        ReflectionTestUtils.setField(publisher, "rocketMQTemplate", rocket);
        var threads = java.util.concurrent.Executors.newFixedThreadPool(50);
        try {
            var tasks = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 50; i++) {
                tasks.add(threads.submit(() -> {
                    LoginUserContextHolder.setUserId(1L);
                    try {
                        publisher.submit(2L, action, target);
                    } catch (com.quanxiaoha.framework.common.exception.BizException expected) {
                        var code = "LIKE".equals(action)
                                ? (target ? ResponseCodeEnum.NOTE_ALREADY_LIKED : ResponseCodeEnum.NOTE_NOT_LIKED)
                                : (target ? ResponseCodeEnum.NOTE_ALREADY_COLLECTED : ResponseCodeEnum.NOTE_NOT_COLLECTED);
                        assertEquals(code.getErrorCode(), expected.getErrorCode());
                    } finally {
                        LoginUserContextHolder.remove();
                    }
                }));
            }
            for (var task : tasks) task.get(15, java.util.concurrent.TimeUnit.SECONDS);
            verify(rocket, times(1)).syncSendOrderly(eq(NoteInteractionEvent.TOPIC), any(Message.class), eq("1"));
        } finally {
            threads.shutdownNow();
            if (liveRedis != null) {
                liveRedis.delete(keys);
                factory.destroy();
            }
        }
    }
    private java.util.List<String> interactionTestKeys(String action) {
        String list = "LIKE".equals(action)
                ? com.quanxiaoha.xiaohashu.note.biz.constant.RedisKeyConstants.buildUserNoteLikeZSetKey(1L)
                : com.quanxiaoha.xiaohashu.note.biz.constant.RedisKeyConstants.buildUserNoteCollectZSetKey(1L);
        return java.util.List.of(list, list + ":version", list + ":pending:2");
    }
}
