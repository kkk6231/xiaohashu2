package com.quanxiaoha.xiaohashu.user.relation.biz.domain.dataobject;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 本地消息投递使用的数据对象；发送状态由 Mapper 原子更新。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RelationOutboxDO {
    /** 事件唯一标识，重复发送时保持不变，供消费者去重。 */
    private Long eventId;
    /** 关联的 Following 主表 ID。 */
    private Long relationId;
    /** 同一关系的业务版本，供消费者拒绝旧版本事件。 */
    private Long relationVersion;
    /** 完整事件 JSON，重试直接使用原消息体；事件类型（关注/取关）已在 payload 里。 */
    private String payload;
    /** 已记录的发送失败次数，用于排查反复失败的消息。 */
    private Integer retryCount;
}
