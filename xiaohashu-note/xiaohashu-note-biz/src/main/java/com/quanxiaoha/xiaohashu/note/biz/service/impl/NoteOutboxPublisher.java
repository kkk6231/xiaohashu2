package com.quanxiaoha.xiaohashu.note.biz.service.impl;

import com.quanxiaoha.xiaohashu.count.api.event.NoteCountEvent;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteEventOutboxMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.UUID;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.core.StringRedisTemplate;
import com.quanxiaoha.xiaohashu.note.biz.constant.RedisKeyConstants;
import com.quanxiaoha.xiaohashu.note.biz.constant.MQConstants;

@Component
@EnableScheduling
@Slf4j
public class NoteOutboxPublisher {
    private static final RedisScript<Long> INVALIDATE_DETAIL =
            RedisScript.of("return redis.call('DEL', KEYS[1], KEYS[2])", Long.class);

    @Resource
    private NoteEventOutboxMapper outboxMapper;
    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Resource(name = "stringRedisTemplate")
    private StringRedisTemplate redisTemplate;

    /** 领取后再发送，不持有数据库事务等待 Broker；发送结果未知时保留原事件重试。 */
    @Scheduled(fixedDelayString = "${note.outbox.scan-delay-millis:1000}")
    public void scan() {
        for (var row : outboxMapper.candidates()) {
            String token = UUID.randomUUID().toString();
            if (outboxMapper.claim(row.getId(), token) != 1) continue;
            try {
                if ("CACHE_INVALIDATE".equals(row.getEventType())) {
                    redisTemplate.execute(INVALIDATE_DETAIL, List.of(
                            RedisKeyConstants.buildNoteDetailKey(row.getNoteId()),
                            RedisKeyConstants.buildNoteDetailRefillKey(row.getNoteId())));
                    var cacheResult = rocketMQTemplate.syncSend(
                            MQConstants.TOPIC_DELETE_NOTE_LOCAL_CACHE,
                            row.getNoteId());
                    if (cacheResult.getSendStatus() != SendStatus.SEND_OK) {
                        throw new IllegalStateException("缓存失效广播未确认");
                    }
                    outboxMapper.sent(row.getId(), token);
                    continue;
                }
                var result = rocketMQTemplate.syncSend(NoteCountEvent.TOPIC,
                        MessageBuilder.withPayload(row.getPayload()).build(), 3000);
                if (result.getSendStatus() != SendStatus.SEND_OK) {
                    throw new IllegalStateException("Broker 未确认作品计数事件");
                }
                outboxMapper.sent(row.getId(), token);
            } catch (Exception exception) {
                outboxMapper.failed(row.getId(), token);
                log.warn("作品计数事件发送失败，保留事件重试，eventId: {}", row.getId(), exception);
            }
        }
    }
}
