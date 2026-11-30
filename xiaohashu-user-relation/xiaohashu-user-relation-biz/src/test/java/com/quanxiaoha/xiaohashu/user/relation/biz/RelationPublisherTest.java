package com.quanxiaoha.xiaohashu.user.relation.biz;

import com.quanxiaoha.xiaohashu.user.relation.biz.config.RelationProperties;
import com.quanxiaoha.xiaohashu.user.relation.biz.domain.dataobject.RelationOutboxDO;
import com.quanxiaoha.xiaohashu.user.relation.biz.domain.mapper.RelationOutboxDOMapper;
import com.quanxiaoha.xiaohashu.user.relation.biz.service.impl.RelationOutboxPublisher;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RelationPublisherTest {
    @Test
    void brokerFailureNeverMarksSent() {
        run(SendStatus.FLUSH_DISK_TIMEOUT, false);
    }

    @Test
    void onlySendOkAcknowledgesOutbox() {
        run(SendStatus.SEND_OK, true);
    }

    @Test
    void transportExceptionNeverMarksSent() {
        run(null, false);
    }

    /** 通过扫描入口验证领取、发送和状态回写的完整流程。 */
    private void run(SendStatus status, boolean sent) {
        RelationOutboxDOMapper mapper = mock(RelationOutboxDOMapper.class);
        RocketMQTemplate mq = mock(RocketMQTemplate.class);
        RelationProperties properties = new RelationProperties();
        RelationOutboxDO row = RelationOutboxDO.builder()
                .eventId(1L)
                .relationId(2L)
                .retryCount(0)
                .payload("{}")
                .build();
        when(mapper.candidates(properties.getDispatchBatchSize())).thenReturn(List.of(row));
        when(mapper.claim(eq(1L), anyLong())).thenReturn(1);

        SendResult result = new SendResult();
        result.setSendStatus(status);
        when(mq.syncSend(anyString(), any(Message.class), anyLong())).thenReturn(result);
        if (status == null) {
            when(mq.syncSend(anyString(), any(Message.class), anyLong()))
                    .thenThrow(new IllegalStateException("connection lost"));
        }

        RelationOutboxPublisher publisher = new RelationOutboxPublisher();
        ReflectionTestUtils.setField(publisher, "relationOutboxDOMapper", mapper);
        ReflectionTestUtils.setField(publisher, "rocketMQTemplate", mq);
        ReflectionTestUtils.setField(publisher, "relationProperties", properties);
        publisher.scan();

        if (sent) {
            verify(mapper).sent(1L);
            verify(mapper, never()).failed(anyLong(), anyInt(), anyString());
        } else {
            verify(mapper, never()).sent(anyLong());
            verify(mapper).failed(eq(1L), anyInt(), anyString());
        }
    }
}
