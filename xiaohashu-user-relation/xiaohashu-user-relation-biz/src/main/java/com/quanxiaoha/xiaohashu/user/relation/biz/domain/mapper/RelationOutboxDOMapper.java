package com.quanxiaoha.xiaohashu.user.relation.biz.domain.mapper;

import com.quanxiaoha.xiaohashu.user.relation.biz.domain.dataobject.RelationOutboxDO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface RelationOutboxDOMapper {
    /**
     * 插入一条待发送事件，主键（同时也是 eventId）回写到入参对象。
     * 与业务事实处于同一个事务：事实回滚时事件一起回滚。
     */
    int insert(RelationOutboxDO row);

    /**
     * 回填事件内容（payload）。
     * 先插入占位行拿到自增主键，再把包含 eventId 的完整事件写回来，两步同事务。
     */
    int payload(RelationOutboxDO row);

    /**
     * 扫描到期的待发送事件，同时找回长时间未完成的“发送中”事件。
     * 投递端不强制事件顺序，由消费者使用关系版本和事件 ID 处理乱序与重复。
     */
    List<RelationOutboxDO> candidates(@Param("limit") int limit);

    /**
     * 原子地把一条事件标记为“发送中”。
     * 下次可处理时间同时作为发送超时回收时间，避免实例宕机后消息永久停留在发送中。
     *
     * @return 更新行数，1 表示领取成功
     */
    int claim(@Param("id") long id, @Param("recoveryMicros") long recoveryMicros);

    /** Broker 明确返回 SEND_OK 后标记发送成功。 */
    int sent(@Param("id") long id);

    /**
     * 记录发送失败：累加重试次数、设置固定的下次重试时间、保存错误摘要。
     * 不删除事件，等待扫描器再次领取。
     */
    int failed(@Param("id") long id, @Param("delay") int delay, @Param("error") String error);
}
