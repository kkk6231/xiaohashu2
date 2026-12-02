package com.quanxiaoha.xiaohashu.note.biz;

import com.github.benmanes.caffeine.cache.Cache;
import com.quanxiaoha.framework.biz.context.holder.LoginUserContextHolder;
import com.quanxiaoha.framework.common.exception.BizException;
import com.quanxiaoha.framework.common.util.JsonUtils;
import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteDO;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.*;
import com.quanxiaoha.xiaohashu.note.biz.model.vo.*;
import com.quanxiaoha.xiaohashu.note.biz.rpc.*;
import com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteServiceImpl;
import com.quanxiaoha.xiaohashu.user.dto.resp.FindUserByIdRspDTO;
import com.quanxiaoha.xiaohashu.count.api.dto.NoteCountDTO;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 验证详情聚合的并发、失败策略与共享缓存边界。 */
class NoteDetailTest {
    private NoteServiceImpl service;
    private ThreadPoolTaskExecutor executor;
    private UserRpcService users;
    private KeyValueRpcService contents;
    private CountRpcService counts;
    private RelationRpcService relations;
    private ValueOperations<String, String> cache;
    private RedisTemplate<String, String> redis;
    private NoteDOMapper notes;
    private NoteDO note;
    private FindNoteDetailReqVO request;
    private Cache<Long, String> localCache;

    /** 构建独立线程池及下游替身，不依赖真实 Redis 和微服务。 */
    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        service = new NoteServiceImpl();
        localCache = (Cache<Long, String>) ReflectionTestUtils.getField(service, "LOCAL_CACHE");
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(5);
        executor.initialize();
        users = mock(UserRpcService.class);
        contents = mock(KeyValueRpcService.class);
        counts = mock(CountRpcService.class);
        relations = mock(RelationRpcService.class);
        notes = mock(NoteDOMapper.class);
        redis = mock(RedisTemplate.class);
        cache = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(cache);
        when(cache.setIfAbsent(anyString(), anyString(), eq(60L), eq(TimeUnit.SECONDS))).thenReturn(true);
        ReflectionTestUtils.setField(service, "threadPoolTaskExecutor", executor);
        ReflectionTestUtils.setField(service, "userRpcService", users);
        ReflectionTestUtils.setField(service, "keyValueRpcService", contents);
        ReflectionTestUtils.setField(service, "countRpcService", counts);
        ReflectionTestUtils.setField(service, "relationRpcService", relations);
        ReflectionTestUtils.setField(service, "noteDOMapper", notes);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);
        ReflectionTestUtils.setField(service, "noteLikeDOMapper", mock(NoteLikeDOMapper.class));
        ReflectionTestUtils.setField(service, "noteInteractionPublisher", mock(com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteInteractionPublisher.class));
        ReflectionTestUtils.setField(service, "noteCollectionDOMapper", mock(NoteCollectionDOMapper.class));
        LoginUserContextHolder.setUserId(30L);
        note = NoteDO.builder().id(981234L).creatorId(20L).status(1).visible(0)
                .isContentEmpty(false).contentUuid("content-id").build();
        when(notes.selectByPrimaryKey(note.getId())).thenReturn(note);
        request = FindNoteDetailReqVO.builder().id(note.getId()).build();
        FindUserByIdRspDTO author = new FindUserByIdRspDTO();
        author.setNickName("作者");
        when(users.findById(20L)).thenReturn(author);
        when(contents.findNoteContent("content-id")).thenReturn("正文");
        when(counts.findNote(note.getId())).thenReturn(new NoteCountDTO());
        when(relations.isFollowing(30L, 20L)).thenReturn(true);
    }

    /** 关闭测试线程池并清除当前用户，防止测试之间相互影响。 */
    @AfterEach
    void close() {
        executor.shutdown();
        LoginUserContextHolder.remove();
        localCache.invalidateAll();
    }

    /** 四个 RPC 均已启动才能返回，并验证两级缓存只保存公共详情。 */
    @Test
    void startsFourCallsBeforeWaitingAndCachesOnlyPublicDetail() throws Exception {
        CountDownLatch started = new CountDownLatch(4);
        when(users.findById(20L)).thenAnswer(invocation -> {
            started.countDown();
            assertTrue(started.await(2, TimeUnit.SECONDS));
            FindUserByIdRspDTO author = new FindUserByIdRspDTO();
            author.setNickName("作者");
            return author;
        });
        when(contents.findNoteContent("content-id")).thenAnswer(invocation -> {
            started.countDown();
            assertTrue(started.await(2, TimeUnit.SECONDS));
            return "正文";
        });
        when(counts.findNote(note.getId())).thenAnswer(invocation -> {
            started.countDown();
            assertTrue(started.await(2, TimeUnit.SECONDS));
            return new NoteCountDTO();
        });
        when(relations.isFollowing(30L, 20L)).thenAnswer(invocation -> {
            started.countDown();
            assertTrue(started.await(2, TimeUnit.SECONDS));
            return true;
        });
        FindNoteDetailRspVO detail = service.findNoteDetail(request).getData();
        assertEquals("作者", detail.getCreatorName());
        assertTrue(detail.getFollowing());
        assertTrue(detail.isCountsAvailable());
        verify(users, never()).findById(30L);
        ArgumentCaptor<String> cachedJson = ArgumentCaptor.forClass(String.class);
        verify(redis, timeout(1000)).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                anyList(), anyString(), cachedJson.capture(), anyLong());
        FindNoteDetailRspVO cached = JsonUtils.parseObject(cachedJson.getValue(), FindNoteDetailRspVO.class);
        assertNull(cached.getFollowing());
        assertNull(cached.getLikeTotal());

        FindNoteDetailRspVO localCachedDetail = JsonUtils.parseObject(
                localCache.getIfPresent(note.getId()), FindNoteDetailRspVO.class);
        assertNotNull(localCachedDetail);
        assertNull(localCachedDetail.getFollowing());
        assertNull(localCachedDetail.getLikeTotal());
    }

    /** 正文失败必须返回明确业务异常，不能把缺失正文作为成功详情缓存。 */
    @Test
    void contentFailureReturnsBusinessError() {
        when(contents.findNoteContent("content-id")).thenThrow(new IllegalStateException("KV unavailable"));
        BizException failure = assertThrows(BizException.class, () -> service.findNoteDetail(request));
        assertEquals("NOTE-20012", failure.getErrorCode());
        verify(redis, never()).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                anyList(), anyString(), anyString(), anyLong());
    }

    /** 作者资料无缓存且查询失败时返回明确错误。 */
    @Test
    void missingAuthorReturnsBusinessError() {
        when(users.findById(20L)).thenReturn(null);
        BizException failure = assertThrows(BizException.class, () -> service.findNoteDetail(request));
        assertEquals("NOTE-20013", failure.getErrorCode());
    }

    /** 计数和关系失败仅将对应字段标记未知，不影响正文展示。 */
    @Test
    void optionalFailuresReturnUnknownStates() {
        when(counts.findNote(note.getId())).thenThrow(new IllegalStateException("count unavailable"));
        when(relations.isFollowing(30L, 20L)).thenThrow(new IllegalStateException("relation unavailable"));
        FindNoteDetailRspVO detail = service.findNoteDetail(request).getData();
        assertEquals("正文", detail.getContent());
        assertFalse(detail.isCountsAvailable());
        assertNull(detail.getLikeTotal());
        assertNull(detail.getCollectTotal());
        assertFalse(detail.isFollowingAvailable());
        assertNull(detail.getFollowing());
    }

    /** 下游不及时返回时按聚合超时降级，并在结束后释放模拟阻塞任务。 */
    @Test
    void relationTimeoutDoesNotFailDetail() {
        ReflectionTestUtils.setField(service, "detailRpcTimeoutMillis", 300L);
        CountDownLatch release = new CountDownLatch(1);
        when(relations.isFollowing(30L, 20L)).thenAnswer(invocation -> {
            release.await(5, TimeUnit.SECONDS);
            return true;
        });
        try {
            FindNoteDetailRspVO detail = service.findNoteDetail(request).getData();
            assertFalse(detail.isFollowingAvailable());
            assertNull(detail.getFollowing());
        } finally {
            release.countDown();
        }
    }

    @Test
    void anonymousCannotReadPrivateNoteFromDatabase() {
        LoginUserContextHolder.remove();
        note.setVisible(1);
        assertThrows(BizException.class, () -> service.findNoteDetail(request));
        verifyNoInteractions(contents);
    }

    @Test
    void anonymousCannotReadPrivateNoteFromRedisEvenWithStalePublicVisibility() {
        LoginUserContextHolder.remove();
        note.setVisible(1);
        var cached = FindNoteDetailRspVO.builder().id(note.getId()).creatorId(20L)
                .content("private content").visible(0).build();
        when(cache.get(anyString())).thenReturn(JsonUtils.toJsonString(cached));
        assertThrows(BizException.class, () -> service.findNoteDetail(request));
        verifyNoInteractions(contents);
    }

    @Test
    void anonymousCannotReadPrivateNoteFromLocalCacheEvenWithStalePublicVisibility() {
        LoginUserContextHolder.remove();
        note.setVisible(1);
        var cached = FindNoteDetailRspVO.builder().id(note.getId()).creatorId(20L)
                .content("private content").visible(0).build();
        localCache.put(note.getId(), JsonUtils.toJsonString(cached));
        assertThrows(BizException.class, () -> service.findNoteDetail(request));
        verifyNoInteractions(contents);
    }

    /** 缓存复用正文，但读取最新作者资料；匿名访问不发起关系查询。 */
    @Test
    void cachedAnonymousDetailSkipsCoreRpcAndRelation() {
        LoginUserContextHolder.remove();
        FindNoteDetailRspVO cached = FindNoteDetailRspVO.builder().id(note.getId()).creatorId(20L)
                .creatorName("缓存作者").content("缓存正文").visible(0).build();
        when(cache.get(anyString())).thenReturn(JsonUtils.toJsonString(cached));
        FindNoteDetailRspVO detail = service.findNoteDetail(request).getData();
        assertEquals("缓存正文", detail.getContent());
        assertEquals("作者", detail.getCreatorName());
        assertFalse(detail.getFollowing());
        verify(users).findById(20L);
        verifyNoInteractions(contents, relations);
    }
    @Test
    void invalidationWhileDetailIsLoadingPreventsLocalRefill() throws Exception {
        var reading = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(contents.findNoteContent("content-id")).thenAnswer(call -> {
            reading.countDown();
            assertTrue(release.await(2, TimeUnit.SECONDS));
            return "旧正文";
        });
        var caller = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var detail = caller.submit(() -> service.findNoteDetail(request));
            assertTrue(reading.await(2, TimeUnit.SECONDS));
            service.deleteNoteLocalCache(note.getId());
            release.countDown();
            assertEquals("旧正文", detail.get(3, TimeUnit.SECONDS).getData().getContent());
            assertNull(localCache.getIfPresent(note.getId()));
        } finally {
            release.countDown();
            caller.shutdownNow();
        }
    }
    @Test
    void queuedOldRedisRefillIsRejectedAfterOutboxInvalidation() {
        String port = System.getenv("NOTE_TEST_REDIS_PORT");
        Assumptions.assumeTrue(port != null, "独立测试 Redis 未启动");
        var factory = new org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory(
                "127.0.0.1", Integer.parseInt(port));
        factory.afterPropertiesSet();
        var realRedis = new com.quanxiaoha.xiaohashu.note.biz.config.RedisTemplateConfig().redisTemplate(factory);
        var keys = java.util.List.of(
                com.quanxiaoha.xiaohashu.note.biz.constant.RedisKeyConstants.buildNoteDetailKey(note.getId()),
                com.quanxiaoha.xiaohashu.note.biz.constant.RedisKeyConstants.buildNoteDetailRefillKey(note.getId()));
        try {
            realRedis.delete(keys);
            ReflectionTestUtils.setField(service, "redisTemplate", realRedis);
            var rebuild = spy(executor);
            doReturn(mock(java.util.concurrent.Future.class)).when(rebuild).submit(any(Runnable.class));
            ReflectionTestUtils.setField(service, "threadPoolTaskExecutor", rebuild);
            assertEquals("正文", service.findNoteDetail(request).getData().getContent());

            var tasks = mock(NoteEventOutboxMapper.class);
            var outbox = new com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteOutboxPublisher();
            var rocket = mock(org.apache.rocketmq.spring.core.RocketMQTemplate.class);
            var sent = new org.apache.rocketmq.client.producer.SendResult();
            sent.setSendStatus(org.apache.rocketmq.client.producer.SendStatus.SEND_OK);
            when(rocket.syncSend(anyString(), (Object) eq(note.getId()))).thenReturn(sent);
            when(tasks.candidates()).thenReturn(java.util.List.of(
                    com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteEventOutboxDO.builder()
                            .id(1L).noteId(note.getId()).eventType("CACHE_INVALIDATE").build()));
            when(tasks.claim(eq(1L), anyString())).thenReturn(1);
            ReflectionTestUtils.setField(outbox, "outboxMapper", tasks);
            ReflectionTestUtils.setField(outbox, "rocketMQTemplate", rocket);
            ReflectionTestUtils.setField(outbox, "redisTemplate",
                    new org.springframework.data.redis.core.StringRedisTemplate(factory));
            outbox.scan();
            service.deleteNoteLocalCache(note.getId());
            verify(tasks).sent(eq(1L), anyString());

            var refill = ArgumentCaptor.forClass(Runnable.class);
            verify(rebuild).submit(refill.capture());
            when(contents.findNoteContent("content-id")).thenReturn("新版正文");
            assertEquals("新版正文", service.findNoteDetail(request).getData().getContent());
            // 新查询已创建新令牌，旧任务仍不能回填。
            refill.getValue().run();
            assertNull(realRedis.opsForValue().get(keys.get(0)));
            verify(rebuild, times(2)).submit(refill.capture());
            refill.getValue().run();
            assertEquals("新版正文", JsonUtils.parseObject(
                    (String) realRedis.opsForValue().get(keys.get(0)), FindNoteDetailRspVO.class).getContent());
        } finally {
            realRedis.delete(keys);
            factory.destroy();
        }
    }

    @Test
    void reusedRpcThreadReceivesOnlyCurrentRequestIdentity() throws Exception {
        var rpc = new ThreadPoolTaskExecutor();
        rpc.setCorePoolSize(1);
        rpc.setMaxPoolSize(1);
        rpc.initialize();
        ReflectionTestUtils.setField(service, "threadPoolTaskExecutor", rpc);
        var identities = new java.util.ArrayList<Long>();
        when(contents.findNoteContent("content-id")).thenAnswer(call -> {
            identities.add(LoginUserContextHolder.getUserId());
            return "正文";
        });
        try {
            for (Long user : java.util.Arrays.asList(30L, 31L, null)) {
                LoginUserContextHolder.remove();
                if (user != null) LoginUserContextHolder.setUserId(user);
                service.deleteNoteLocalCache(note.getId());
                service.findNoteDetail(request);
                assertNull(rpc.submit(LoginUserContextHolder::getUserId).get(2, TimeUnit.SECONDS));
            }
            assertEquals(java.util.Arrays.asList(30L, 31L, null), identities);
        } finally {
            rpc.shutdown();
        }
    }

    @Test
    void callerRunsKeepsRequestIdentity() {
        var rpc = new ThreadPoolTaskExecutor();
        rpc.setCorePoolSize(1);
        rpc.setMaxPoolSize(1);
        rpc.setQueueCapacity(0);
        rpc.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        rpc.initialize();
        var release = new CountDownLatch(1);
        ReflectionTestUtils.setField(service, "threadPoolTaskExecutor", rpc);
        Thread caller = Thread.currentThread();
        when(contents.findNoteContent("content-id")).thenAnswer(call -> {
            assertSame(caller, Thread.currentThread());
            assertEquals(30L, LoginUserContextHolder.getUserId());
            return "正文";
        });
        try {
            rpc.submit(() -> release.await(5, TimeUnit.SECONDS));
            assertEquals("正文", service.findNoteDetail(request).getData().getContent());
            assertEquals(30L, LoginUserContextHolder.getUserId());
        } finally {
            release.countDown();
            rpc.shutdown();
        }
    }

    @Test
    void feignTimeoutsBindByClientContextId() {
        try (var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.register(FeignPropertiesTestConfig.class,
                    com.quanxiaoha.xiaohashu.note.biz.config.ThreadPoolConfig.class);
            context.refresh();
            var config = context.getBean(org.springframework.cloud.openfeign.FeignClientProperties.class).getConfig();
            java.util.Map.of("xiaohashu-user", 2000, "xiaohashu-kv", 2500, "counts", 1500,
                    "noteRelationClient", 1500).forEach((name, readTimeout) -> {
                assertEquals(500, config.get(name).getConnectTimeout());
                assertEquals(readTimeout, config.get(name).getReadTimeout());
            });
        }
    }

    @org.springframework.boot.context.properties.EnableConfigurationProperties(
            org.springframework.cloud.openfeign.FeignClientProperties.class)
    static class FeignPropertiesTestConfig {
    }
}
