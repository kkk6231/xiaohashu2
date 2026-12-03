package com.quanxiaoha.xiaohashu.count.biz.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.quanxiaoha.xiaohashu.count.api.dto.CountChangeDTO;
import com.quanxiaoha.xiaohashu.count.api.event.NoteCountEvent;
import com.quanxiaoha.xiaohashu.count.biz.service.CountService;
import com.quanxiaoha.xiaohashu.count.biz.util.CountSeenBucketUtils;
import com.quanxiaoha.xiaohashu.user.relation.api.event.RelationEvent;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.client.consumer.listener.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import lombok.extern.slf4j.Slf4j;
import java.util.*;

@Configuration
@Slf4j
public class CountEventBatchConsumer {
    // 关系事件最多拆为两个目标，100 条消息对应最多 200 条计数变更。
    private static final int CONSUME_BATCH_SIZE = 100;
    /**
     * 注册关系事件消费者（消费组 counter-relation-v1）。
     * 每批最多 100 条，所有目标写成功才确认消息。
     */
    @Bean(initMethod = "start", destroyMethod = "shutdown")
    public DefaultMQPushConsumer relationCounterConsumer(@Value("${rocketmq.name-server}") String server,
            ObjectMapper mapper, CountService service) throws Exception {
        return create("counter-relation-v1", RelationEvent.TOPIC, server, mapper, service, true);
    }

    /**
     * 注册作品事件消费者（消费组 counter-note-v1），处理笔记发布与删除事件。
     */
    @Bean(initMethod = "start", destroyMethod = "shutdown")
    public DefaultMQPushConsumer noteCounterConsumer(@Value("${rocketmq.name-server}") String server,
            ObjectMapper mapper, CountService service) throws Exception {
        return create("counter-note-v1", NoteCountEvent.TOPIC, server, mapper, service, false);
    }

    /**
     * 创建消费者：并发消费、每批 100 条，只有本批全部目标成功才返回成功。
     * 关系与作品事件的增量可以交换累加，因此不需要顺序消费；失败整批重投，靠 seen 去重。
     */
    private DefaultMQPushConsumer create(String group, String topic, String server, ObjectMapper mapper,
            CountService service, boolean relationEvent) throws Exception {
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(group);
        consumer.setNamesrvAddr(server);
        consumer.setConsumeFromWhere(org.apache.rocketmq.common.consumer.ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.subscribe(topic, "*");
        consumer.setConsumeMessageBatchMaxSize(CONSUME_BATCH_SIZE);
        consumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
            try {
                List<CountChangeDTO> changes = new ArrayList<>();
                // 先解析整批消息，再应用计数变更；解析失败仍由原异常分支请求整批重投。
                for (MessageExt message : messages) {
                    if (relationEvent) {
                        changes.addAll(relationChanges(mapper.readValue(message.getBody(), RelationEvent.class)));
                    } else {
                        changes.addAll(noteChanges(mapper.readValue(message.getBody(), NoteCountEvent.class)));
                    }
                }
                // 所有目标写入成功才确认本批消息；失败重投时，Redis 按目标和事件键去重。
                service.apply(changes);
                return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
            } catch (Exception exception) {
                log.error("计数批量更新失败，保留原消息重试，topic: {}", topic, exception);
                return ConsumeConcurrentlyStatus.RECONSUME_LATER;
            }
        });
        return consumer;
    }

    /** 一次关注变更同时影响发起人的关注数和对方的粉丝数。 */
    public static List<CountChangeDTO> relationChanges(RelationEvent event) {
        event.validate();
        long delta = event.getType() == 1 ? 1 : -1;
        // 同一事件分别影响两个用户，计数服务在各自目标内独立去重。
        String eventKey = "relation:" + event.getEventId();
        String seenBucket = CountSeenBucketUtils.from(event.getUpdateTime());
        return List.of(new CountChangeDTO(eventKey, seenBucket, "user", event.getFromUserId(),
                        Map.of("followingTotal", delta)),
                new CountChangeDTO(eventKey, seenBucket, "user", event.getToUserId(), Map.of("fansTotal", delta)));
    }

    /** 删除作品按删除事务保存的互动快照扣减作者总数，重试时不重新查询快照。 */
    public static List<CountChangeDTO> noteChanges(NoteCountEvent event) {
        if (event.getEventId() == null || event.getNoteId() == null || event.getAuthorId() == null) {
            throw new IllegalArgumentException("作品计数事件不完整");
        }
        Map<String, Long> deltas;
        if ("NOTE_PUBLISHED".equals(event.getEventType())) {
            deltas = Map.of("worksTotal", 1L);
        } else if ("NOTE_DELETED".equals(event.getEventType())) {
            if (event.getRemovedLikeTotal() < 0 || event.getRemovedCollectTotal() < 0) {
                throw new IllegalArgumentException("删除快照不能为负");
            }
            deltas = Map.of("worksTotal", -1L, "likesReceivedTotal", -event.getRemovedLikeTotal(),
                    "collectsReceivedTotal", -event.getRemovedCollectTotal());
        } else if ("NOTE_DELETED_INTERACTION".equals(event.getEventType())) {
            long likes = event.getRemovedLikeTotal();
            long collects = event.getRemovedCollectTotal();
            if (Math.abs(likes) > 1 || Math.abs(collects) > 1 || Math.abs(likes) + Math.abs(collects) != 1) {
                throw new IllegalArgumentException("迟到互动补偿必须为单个正负增量");
            }
            deltas = Map.of("likesReceivedTotal", likes, "collectsReceivedTotal", collects);
        } else {
            throw new IllegalArgumentException("未知作品计数事件");
        }
        String seenBucket = CountSeenBucketUtils.from(event.getOccurredAt());
        return List.of(new CountChangeDTO("note:" + event.getEventId(), seenBucket,
                "user", event.getAuthorId(), deltas));
    }
}
