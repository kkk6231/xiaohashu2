package com.quanxiaoha.xiaohashu.user.relation.biz.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.quanxiaoha.framework.common.exception.BizException;
import com.quanxiaoha.xiaohashu.user.relation.api.event.RelationEvent;
import com.quanxiaoha.xiaohashu.user.relation.biz.config.RelationProperties;
import com.quanxiaoha.xiaohashu.user.relation.biz.domain.dataobject.RelationDO;
import com.quanxiaoha.xiaohashu.user.relation.biz.domain.dataobject.RelationOutboxDO;
import com.quanxiaoha.xiaohashu.user.relation.biz.domain.mapper.RelationDOMapper;
import com.quanxiaoha.xiaohashu.user.relation.biz.domain.mapper.RelationOutboxDOMapper;
import com.quanxiaoha.xiaohashu.user.relation.biz.enums.FollowUnfollowTypeEnum;
import com.quanxiaoha.xiaohashu.user.relation.biz.enums.ResponseCodeEnum;
import jakarta.annotation.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallbackWithoutResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * @description: 关注与取关写入服务，负责关系主表和本地消息的事务一致性。
 */
@Service
public class RelationCommandService {
    @Resource
    private RelationDOMapper relationDOMapper;
    @Resource
    private RelationOutboxDOMapper relationOutboxDOMapper;
    @Resource
    private TransactionTemplate transactionTemplate;
    @Resource
    private RelationProperties relationProperties;
    @Resource
    private ObjectMapper objectMapper;

    /**
     * 更新关系状态。
     * 关系事实与 Outbox 事件由同一本地事务提交，事务成功后由定时扫描器统一投递。
     */
    public boolean change(long fromUserId, long toUserId, boolean followOperation) {
        if (followOperation) {
            // 已关注时直接返回；上限是尽力检查，并发时允许少量超量。
            RelationDO current = relationDOMapper.following(fromUserId, toUserId);
            if (current != null && FollowUnfollowTypeEnum.FOLLOW.getCode().equals(current.getType())) {
                return true;
            }
            if (relationDOMapper.followingCount(fromUserId) >= relationProperties.getMaxFollowing()) {
                throw new BizException(ResponseCodeEnum.FOLLOWING_COUNT_LIMIT);
            }
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                transactionTemplate.execute(new TransactionCallbackWithoutResult() {
                    @Override
                    protected void doInTransactionWithoutResult(TransactionStatus transactionStatus) {
                        changeInTransaction(fromUserId, toUserId, followOperation);
                    }
                });
                break;
            } catch (DuplicateKeyException | OptimisticLockingFailureException exception) {
                // 唯一键冲突或版本冲突时，前一事务已回滚；下一次 execute 重新读取主库状态
                if (attempt == 2) {
                    throw exception;
                }
            }
        }
        return followOperation;
    }

    /** 在同一事务中修改关系事实并记录 Outbox 事件。 */
    private void changeInTransaction(
            long fromUserId, long toUserId, boolean followOperation) {
        RelationDO relationDO = relationDOMapper.following(fromUserId, toUserId);
        // 已是目标状态时直接返回，避免重复生成关系事件
        boolean alreadyFollowing = relationDO != null
                && FollowUnfollowTypeEnum.FOLLOW.getCode().equals(relationDO.getType());
        if (alreadyFollowing == followOperation) {
            return;
        }

        // 取关保留关系记录，再次关注继续递增版本，防止旧消息覆盖新状态
        if (relationDO == null) {
            relationDO = RelationDO.builder()
                    .fromUserId(fromUserId)
                    .toUserId(toUserId)
                    .type(FollowUnfollowTypeEnum.FOLLOW.getCode())
                    .version(1L)
                    .updateTime(relationDOMapper.now())
                    .build();
            relationDOMapper.insert(relationDO);
        } else {
            Integer relationType = FollowUnfollowTypeEnum.UNFOLLOW.getCode();
            if (followOperation) {
                relationType = FollowUnfollowTypeEnum.FOLLOW.getCode();
            }
            relationDO.setType(relationType);
            relationDO.setVersion(relationDO.getVersion() + 1);
            relationDO.setUpdateTime(relationDOMapper.now());
            if (relationDOMapper.update(relationDO) != 1) {
                throw new OptimisticLockingFailureException("关系版本已变化，请重试");
            }
        }
        // 关系变更和本地消息必须由同一个数据库事务提交
        appendEvent(relationDO);
    }

    /** 分配事件 ID 后回填消息体；任一步失败都回滚整笔事务。 */
    private void appendEvent(RelationDO relationDO) {
        // 先插入以获取数据库生成的 eventId，再将它写入消息体
        // 两步都在当前事务内，投递器只能看到提交后的完整消息
        RelationOutboxDO outboxDO = RelationOutboxDO.builder()
                .relationId(relationDO.getId())
                .relationVersion(relationDO.getVersion())
                .payload("{}")
                .build();
        relationOutboxDOMapper.insert(outboxDO);
        RelationEvent relationEvent = RelationEvent.builder()
                .eventId(outboxDO.getEventId())
                .relationId(relationDO.getId())
                .fromUserId(relationDO.getFromUserId())
                .toUserId(relationDO.getToUserId())
                .type(relationDO.getType())
                .relationVersion(relationDO.getVersion())
                .updateTime(relationDO.getUpdateTime())
                .build();
        try {
            outboxDO.setPayload(objectMapper.writeValueAsString(relationEvent));
        } catch (Exception exception) {
            throw new IllegalStateException("关系事件序列化失败", exception);
        }
        if (relationOutboxDOMapper.payload(outboxDO) != 1) {
            throw new IllegalStateException("回填本地消息内容失败");
        }
    }
}
