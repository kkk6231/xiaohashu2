package com.quanxiaoha.xiaohashu.user.relation.biz.service.impl;

import com.quanxiaoha.xiaohashu.user.relation.biz.config.RelationProperties;
import com.quanxiaoha.xiaohashu.user.relation.biz.constant.MQConstants;
import com.quanxiaoha.xiaohashu.user.relation.biz.domain.dataobject.RelationOutboxDO;
import com.quanxiaoha.xiaohashu.user.relation.biz.domain.mapper.RelationOutboxDOMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 关系 Outbox 投递器。
 * 定时扫描已提交的本地消息，原子领取后发送到 RocketMQ，失败时保留事件等待重试。
 */
@Component
@Slf4j
public class RelationOutboxPublisher {
    /** 发送失败后的固定重试间隔，避免 MQ 故障时频繁请求 Broker。 */
    private static final int RETRY_DELAY_SECONDS = 30;
    /** 发送中状态的回收时间为 MQ 发送超时的三倍。 */
    private static final int RECOVERY_TIMEOUT_MULTIPLIER = 3;
    /** 毫秒转微秒时使用的换算系数。 */
    private static final long MICROS_PER_MILLISECOND = 1000L;

    @Resource
    private RelationOutboxDOMapper relationOutboxDOMapper;
    @Resource
    private RocketMQTemplate rocketMQTemplate;
    @Resource
    private RelationProperties relationProperties;

    /**
     * 按固定间隔扫描待发送事件。
     * 多实例可能扫描到同一条记录，后续的状态条件更新保证只有一个实例领取成功。
     */
    @Scheduled(fixedDelayString = "${relation.scan-delay-millis:1000}")
    public void scan() {
        try {
            List<RelationOutboxDO> candidates = relationOutboxDOMapper.candidates(
                    relationProperties.getDispatchBatchSize());
            for (RelationOutboxDO candidate : candidates) {
                publish(candidate);
            }
        } catch (Exception exception) {
            log.error("==> 扫描关系本地消息失败", exception);
        }
    }

    /**
     * 原子领取并发送一条 Outbox 事件。
     * 领取成功后会把下次可处理时间推迟，投递实例宕机时可由后续扫描重新领取。
     */
    private void publish(RelationOutboxDO outboxDO) {
        long recoveryMicros = relationProperties.getSendTimeoutMillis()
                * RECOVERY_TIMEOUT_MULTIPLIER * MICROS_PER_MILLISECOND;
        int updatedCount = relationOutboxDOMapper.claim(outboxDO.getEventId(), recoveryMicros);
        if (updatedCount != 1) {
            return;
        }
        sendClaimedMessage(outboxDO);
    }

    /**
     * 同步发送已领取的事件。
     * 只有 Broker 明确返回 SEND_OK 才标记成功，超时和异常均保留事件等待重试。
     */
    private void sendClaimedMessage(RelationOutboxDO outboxDO) {
        try {
            Message<String> message = MessageBuilder.withPayload(outboxDO.getPayload())
                    .setHeader("KEYS", String.valueOf(outboxDO.getEventId()))
                    .build();
            SendResult sendResult = rocketMQTemplate.syncSend(
                    MQConstants.TOPIC_RELATION_CHANGED,
                    message,
                    relationProperties.getSendTimeoutMillis());
            if (sendResult == null || sendResult.getSendStatus() != SendStatus.SEND_OK) {
                throw new IllegalStateException("Broker 未确认关系消息发送成功");
            }
            relationOutboxDOMapper.sent(outboxDO.getEventId());
        } catch (Exception exception) {
            recordSendFailure(outboxDO, exception);
        }
    }

    /** 记录发送失败并设置固定重试时间，不删除本地消息。 */
    private void recordSendFailure(RelationOutboxDO outboxDO, Exception exception) {
        String errorMessage = exception.toString();
        if (errorMessage.length() > 500) {
            errorMessage = errorMessage.substring(0, 500);
        }
        relationOutboxDOMapper.failed(
                outboxDO.getEventId(), RETRY_DELAY_SECONDS, errorMessage);
        log.warn("==> 关系消息发送失败，保留消息等待重试，eventId: {}",
                outboxDO.getEventId(), exception);
    }
}
