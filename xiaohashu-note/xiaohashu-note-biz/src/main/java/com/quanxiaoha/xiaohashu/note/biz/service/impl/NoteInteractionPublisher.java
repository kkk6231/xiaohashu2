package com.quanxiaoha.xiaohashu.note.biz.service.impl;

import com.quanxiaoha.framework.biz.context.holder.LoginUserContextHolder;
import com.quanxiaoha.framework.common.exception.BizException;
import com.quanxiaoha.framework.common.response.Response;
import com.quanxiaoha.framework.common.util.JsonUtils;
import com.quanxiaoha.xiaohashu.count.api.event.NoteInteractionEvent;
import com.quanxiaoha.xiaohashu.note.biz.constant.RedisKeyConstants;
import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteDO;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteLikeDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteCollectionDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.enums.NoteStatusEnum;
import com.quanxiaoha.xiaohashu.note.biz.enums.NoteVisibleEnum;
import com.quanxiaoha.xiaohashu.note.biz.enums.ResponseCodeEnum;
import jakarta.annotation.Resource;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.remoting.exception.RemotingConnectException;
import org.apache.rocketmq.client.exception.MQBrokerException;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.common.protocol.ResponseCode;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** 点赞收藏入口：缓存辅助判断后发送一条顺序互动事件。 */
@Service
@Slf4j
public class NoteInteractionPublisher {
    /** 每个用户在 Redis 中保留的最近点赞或收藏记录数。 */
    static final int RECENT_INTERACTION_CACHE_LIMIT = 200;
    private static final long CACHE_SECONDS = 86400;
    private static final long PENDING_SECONDS = 60;
    @Resource
    private RocketMQTemplate rocketMQTemplate;
    @Resource(name = "stringRedisTemplate")
    private StringRedisTemplate redisTemplate;
    @Resource
    private NoteDOMapper noteMapper;
    @Resource
    private NoteLikeDOMapper likeMapper;
    @Resource
    private NoteCollectionDOMapper collectionMapper;

    /** 服务端生成事件身份，并根据 MQ 发送结果决定是否恢复缓存。 */
    public Response<?> submit(long noteId, String action, boolean targetState) {
        Long userId = LoginUserContextHolder.getUserId();
        if (userId == null || userId <= 0 || noteId <= 0 || !("LIKE".equals(action) || "COLLECT".equals(action))) {
            throw new BizException(ResponseCodeEnum.PARAM_NOT_VALID);
        }
        NoteDO note = noteMapper.selectByPrimaryKey(noteId);
        if (note == null || note.getCreatorId() == null || note.getCreatorId() <= 0
                || !Objects.equals(note.getStatus(), NoteStatusEnum.NORMAL.getCode())) {
            throw new BizException(ResponseCodeEnum.NOTE_NOT_FOUND);
        }
        // 私密笔记禁止新增互动，但用户仍可撤销自己的既有互动。
        if (targetState && !Objects.equals(userId, note.getCreatorId())
                && !Objects.equals(note.getVisible(), NoteVisibleEnum.PUBLIC.getCode())) {
            throw new BizException(ResponseCodeEnum.NOTE_PRIVATE);
        }
        boolean like = "LIKE".equals(action);
        String listKey = like ? RedisKeyConstants.buildUserNoteLikeZSetKey(userId)
                : RedisKeyConstants.buildUserNoteCollectZSetKey(userId);
        String pendingKey = listKey + ":pending:" + noteId;
        // 列表版本记录最近修改的事件，发送失败时据此避免清理其他请求已经更新的列表。
        String cacheVersionKey = listKey + ":version";
        String eventId = UUID.randomUUID().toString();
        String previousPending = redisTemplate.opsForValue().get(pendingKey);
        int attempts = 0;
        while (true) {
            // pending 表示异步落库窗口内的操作意图；不存在时以数据库事实表为准。
            if (isActive(userId, noteId, like, previousPending) == targetState) {
                if (like) {
                    throw new BizException(targetState ? ResponseCodeEnum.NOTE_ALREADY_LIKED : ResponseCodeEnum.NOTE_NOT_LIKED);
                }
                throw new BizException(targetState ? ResponseCodeEnum.NOTE_ALREADY_COLLECTED : ResponseCodeEnum.NOTE_NOT_COLLECTED);
            }
            String expected = previousPending == null ? "" : previousPending;
            Long claimed;
            try {
                // 比较读取时的 pending 再更新；状态被其他请求修改时，重新读取后有限次重试。
                claimed = targetState
                        ? executeCacheScript("interaction-zset-add.lua", listKey, cacheVersionKey, pendingKey,
                                String.valueOf(noteId), String.valueOf(System.currentTimeMillis()),
                                String.valueOf(RECENT_INTERACTION_CACHE_LIMIT), String.valueOf(CACHE_SECONDS), eventId,
                                String.valueOf(PENDING_SECONDS), expected)
                        : executeCacheScript("interaction-zset-remove.lua", listKey, cacheVersionKey, pendingKey,
                                String.valueOf(noteId), eventId, String.valueOf(CACHE_SECONDS),
                                String.valueOf(PENDING_SECONDS), expected);
            } catch (RuntimeException exception) {
                invalidateRejectedCache(listKey, cacheVersionKey, pendingKey, eventId, previousPending, noteId);
                throw exception;
            }
            if (Objects.equals(claimed, 1L)) {
                break;
            }
            if (!Objects.equals(claimed, 0L) || ++attempts == 4) {
                throw new BizException(ResponseCodeEnum.SYSTEM_ERROR);
            }
            previousPending = redisTemplate.opsForValue().get(pendingKey);
        }
        NoteInteractionEvent event = NoteInteractionEvent.builder()
                .eventId(eventId)
                .userId(userId)
                .noteId(noteId)
                .authorId(note.getCreatorId())
                .actionType(action)
                .targetState(targetState)
                .occurredAt(java.time.LocalDateTime.now().toString())
                .build();
        event.validate();
        SendResult sendResult;
        try {
            sendResult = rocketMQTemplate.syncSendOrderly(NoteInteractionEvent.TOPIC,
                    MessageBuilder.withPayload(JsonUtils.toJsonString(event)).build(), String.valueOf(userId));
        } catch (RuntimeException exception) {
            if (isDefinitelyRejected(exception)) {
                // 确认没有发送成功，只清理本次事件的临时缓存，允许用户重新操作。
                invalidateRejectedCache(listKey, cacheVersionKey, pendingKey, eventId, previousPending, noteId);
                log.warn("互动消息发送失败，eventId: {}", eventId, exception);
                throw new BizException(ResponseCodeEnum.NOTE_INTERACTION_SEND_FAIL);
            }
            // 响应超时可能发生在 Broker 接收之后，保留临时状态，提示用户刷新确认。
            log.warn("互动消息发送结果暂未确认，eventId: {}", eventId, exception);
            throw new BizException(ResponseCodeEnum.NOTE_INTERACTION_RESULT_UNKNOWN);
        }
        if (sendResult == null || sendResult.getSendStatus() != SendStatus.SEND_OK) {
            // 非 SEND_OK 不能保证消息未被接收，因此也不能直接清理缓存或返回成功。
            log.warn("互动消息发送结果暂未确认，eventId: {}", eventId);
            throw new BizException(ResponseCodeEnum.NOTE_INTERACTION_RESULT_UNKNOWN);
        }
        return Response.success();
    }

    /** 连接未建立、没有路由或 Broker 明确拒绝时认定未发送；其他异常保留为结果未知。 */
    private boolean isDefinitelyRejected(Throwable exception) {
        Throwable cause = exception;
        while (cause != null) {
            // 连接都没有建立，请求尚未发送到 Broker。
            if (cause instanceof RemotingConnectException) {
                return true;
            }
            // 顺序发送在找不到 Topic 路由时尚未向 Broker 发送；其他客户端异常按结果未知处理。
            if (cause instanceof MQClientException) {
                MQClientException clientException = (MQClientException) cause;
                String errorMessage = clientException.getErrorMessage();
                if (errorMessage != null && errorMessage.startsWith("No route info for this topic")) {
                    return true;
                }
            }
            if (cause instanceof MQBrokerException) {
                MQBrokerException brokerException = (MQBrokerException) cause;
                int responseCode = brokerException.getResponseCode();
                return responseCode == ResponseCode.NO_PERMISSION || responseCode == ResponseCode.TOPIC_NOT_EXIST
                        || responseCode == ResponseCode.MESSAGE_ILLEGAL;
            }
            cause = cause.getCause();
        }
        return false;
    }

    /** 若没有后续修改则失效缓存；并发后续操作不会被回滚。 */
    private void invalidateRejectedCache(String listKey, String versionKey, String pendingKey, String eventId,
            String previousPending, long noteId) {
        try {
            Long invalidated = executeCacheScript("interaction-cache-invalidate.lua", listKey, versionKey, pendingKey, eventId,
                    previousPending == null ? "" : previousPending, String.valueOf(PENDING_SECONDS),
                    String.valueOf(noteId), String.valueOf(CACHE_SECONDS));
            if (!Objects.equals(invalidated, 1L)) {
                log.warn("互动发送被拒绝，但缓存已有后续修改，无法安全失效，eventId: {}", eventId);
            }
        } catch (RuntimeException exception) {
            log.error("互动发送被拒绝，缓存失效失败，eventId: {}", eventId, exception);
        }
    }

    /** 对同槽位的列表和版本标记原子执行缓存脚本。 */
    private Long executeCacheScript(String file, String listKey, String versionKey, String pendingKey, String... arguments) {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource("lua/" + file));
        script.setResultType(Long.class);
        return redisTemplate.execute(script, List.of(listKey, versionKey, pendingKey, listKey + ":ready"),
                (Object[]) arguments);
    }

    /** 查询当前用户状态，沿用入口的短期状态与事实表回退规则。 */
    public boolean isActive(long userId, long noteId, boolean like) {
        String listKey = like ? RedisKeyConstants.buildUserNoteLikeZSetKey(userId)
                : RedisKeyConstants.buildUserNoteCollectZSetKey(userId);
        return isActive(userId, noteId, like, redisTemplate.opsForValue().get(listKey + ":pending:" + noteId));
    }

    /** 短期状态优先；过期后以事实表为准，最近列表只用于展示。 */
    private boolean isActive(long userId, long noteId, boolean like, String pending) {
        if (pending != null && pending.endsWith(":1")) {
            return true;
        }
        if (pending != null && pending.endsWith(":0")) {
            return false;
        }
        return like ? likeMapper.selectCountByUserIdAndNoteId(userId, noteId) > 0
                : collectionMapper.selectCountByUserIdAndNoteId(userId, noteId) > 0;
    }
}
