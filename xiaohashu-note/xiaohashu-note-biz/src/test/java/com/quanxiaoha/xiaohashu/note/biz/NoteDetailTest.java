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
        verify(cache, timeout(1000)).set(eq("note:detail:" + note.getId()),
                cachedJson.capture(), anyLong(), eq(TimeUnit.SECONDS));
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
        verify(cache, never()).set(anyString(), anyString(), anyLong(), any(TimeUnit.class));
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

    /** 缓存复用正文和作者资料；匿名访问不发起作者及关系查询。 */
    @Test
    void cachedAnonymousDetailSkipsCoreRpcAndRelation() {
        LoginUserContextHolder.remove();
        FindNoteDetailRspVO cached = FindNoteDetailRspVO.builder().id(note.getId()).creatorId(20L)
                .creatorName("缓存作者").content("缓存正文").visible(0).build();
        when(cache.get(anyString())).thenReturn(JsonUtils.toJsonString(cached));
        FindNoteDetailRspVO detail = service.findNoteDetail(request).getData();
        assertEquals("缓存正文", detail.getContent());
        assertEquals("缓存作者", detail.getCreatorName());
        assertFalse(detail.getFollowing());
        verify(notes, times(1)).selectByPrimaryKey(note.getId());
        verifyNoInteractions(users, contents, relations);
    }

    @Test
    void bothCacheLevelsReuseAuthorAndCheckPermissionOnlyOnceAfterAggregation() {
        String json = JsonUtils.toJsonString(FindNoteDetailRspVO.builder().id(note.getId())
                .creatorId(20L).creatorName("缓存作者").avatar("avatar-ref").visible(0).build());
        for (boolean local : new boolean[]{true, false}) {
            localCache.invalidateAll();
            clearInvocations(notes, users, counts, relations);
            note.setVisible(0);
            when(cache.get(anyString())).thenReturn(json);
            if (local) localCache.put(note.getId(), json);
            var detail = service.findNoteDetail(request).getData();
            assertEquals("缓存作者", detail.getCreatorName());
            assertEquals("avatar-ref", detail.getAvatar());
            verify(notes, times(1)).selectByPrimaryKey(note.getId());
            verifyNoInteractions(users, contents);

            // 聚合过程中变为私密：必须由最后的唯一一次数据库检查拒绝访问。
            clearInvocations(notes);
            when(counts.findNote(note.getId())).thenAnswer(call -> {
                note.setVisible(1);
                return new NoteCountDTO();
            });
            assertThrows(BizException.class, () -> service.findNoteDetail(request));
            verify(notes, times(1)).selectByPrimaryKey(note.getId());
            when(counts.findNote(note.getId())).thenReturn(new NoteCountDTO());
        }
    }

    @Test
    void responseSigningNeverChangesCachedAvatarReference() {
        var author = new FindUserByIdRspDTO();
        author.setNickName("作者");
        author.setAvatar("avatar-ref");
        when(users.findById(20L)).thenReturn(author);
        var first = service.findNoteDetail(request);
        var advice = new com.quanxiaoha.xiaohashu.note.biz.controller.NoteImageSigningAdvice();
        var signer = mock(com.quanxiaoha.xiaohashu.oss.api.FileReadFeignApi.class);
        var response = mock(org.springframework.http.server.ServerHttpResponse.class);
        when(response.getHeaders()).thenReturn(new org.springframework.http.HttpHeaders());
        var sequence = new java.util.concurrent.atomic.AtomicInteger();
        when(signer.sign(anyList())).thenAnswer(call -> {
            int version = sequence.incrementAndGet();
            return ((java.util.List<String>) call.getArgument(0)).stream()
                    .map(value -> value + "?signed=" + version).toList();
        });
        ReflectionTestUtils.setField(advice, "signer", signer);
        advice.beforeBodyWrite(first, null, org.springframework.http.MediaType.APPLICATION_JSON,
                null, null, response);
        assertEquals("avatar-ref?signed=1", first.getData().getAvatar());
        clearInvocations(users);
        var second = service.findNoteDetail(request);
        assertEquals("avatar-ref", second.getData().getAvatar());
        advice.beforeBodyWrite(second, null, org.springframework.http.MediaType.APPLICATION_JSON,
                null, null, response);
        assertEquals("avatar-ref?signed=2", second.getData().getAvatar());
        assertEquals("avatar-ref", JsonUtils.parseObject(localCache.getIfPresent(note.getId()),
                FindNoteDetailRspVO.class).getAvatar());
        verifyNoInteractions(users);
    }
    @Test
    void invalidationWhileDetailIsLoadingMayRefillOldValue() throws Exception {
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
            assertNotNull(localCache.getIfPresent(note.getId()));
        } finally {
            release.countDown();
            caller.shutdownNow();
        }
    }
    @Test
    void detailCachesUseShortTtlAndDoNotContainViewerState() {
        service.findNoteDetail(request);
        var json = ArgumentCaptor.forClass(String.class);
        var seconds = ArgumentCaptor.forClass(Long.class);
        verify(cache).set(eq("note:detail:" + note.getId()), json.capture(), seconds.capture(), eq(TimeUnit.SECONDS));
        assertTrue(seconds.getValue() >= 600 && seconds.getValue() <= 1200);
        var shared = JsonUtils.parseObject(json.getValue(), FindNoteDetailRspVO.class);
        assertFalse(shared.isLiked());
        assertNull(shared.getFollowing());
        assertEquals(60, localCache.policy().expireAfterWrite().orElseThrow().getExpiresAfter(TimeUnit.SECONDS));
        verify(cache, never()).setIfAbsent(anyString(), anyString(), anyLong(), any(TimeUnit.class));
    }

    @Test
    void redisReadAndWriteFailureStillReturnsDatabaseDetailAndFillsLocalCache() {
        when(cache.get(anyString())).thenThrow(new IllegalStateException("Redis unavailable"));
        doThrow(new IllegalStateException("Redis unavailable")).when(cache)
                .set(anyString(), anyString(), anyLong(), eq(TimeUnit.SECONDS));
        assertEquals("正文", service.findNoteDetail(request).getData().getContent());
        assertNotNull(localCache.getIfPresent(note.getId()));
    }

    @Test
    void missingNoteUsesSynchronousShortNegativeCache() {
        when(notes.selectByPrimaryKey(note.getId())).thenReturn(null);
        assertThrows(BizException.class, () -> service.findNoteDetail(request));
        verify(cache).set(eq("note:detail:" + note.getId()), eq("null"),
                longThat(ttl -> ttl >= 30 && ttl <= 60), eq(TimeUnit.SECONDS));
    }

    @Test
    void staleLocalAndRedisDetailsCannotExposeDeletedOrPrivateNote() {
        String json = JsonUtils.toJsonString(FindNoteDetailRspVO.builder()
                .id(note.getId()).creatorId(20L).visible(0).content("旧正文").build());
        for (boolean local : new boolean[]{true, false}) {
            for (boolean deleted : new boolean[]{true, false}) {
                localCache.invalidateAll();
                if (local) localCache.put(note.getId(), json);
                when(cache.get(anyString())).thenReturn(json);
                note.setStatus(deleted ? 2 : 1);
                note.setVisible(deleted ? 0 : 1);
                assertThrows(BizException.class, () -> service.findNoteDetail(request));
            }
        }
    }

    @Test
    void deletionWhileLoadingContentPreventsResponseAndRefill() {
        when(contents.findNoteContent("content-id")).thenAnswer(call -> {
            note.setStatus(2);
            return "旧正文";
        });
        assertThrows(BizException.class, () -> service.findNoteDetail(request));
        verify(cache, never()).set(anyString(), anyString(), anyLong(), any(TimeUnit.class));
        assertNull(localCache.getIfPresent(note.getId()));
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
