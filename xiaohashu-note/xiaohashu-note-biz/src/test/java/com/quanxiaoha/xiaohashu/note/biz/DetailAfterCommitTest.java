package com.quanxiaoha.xiaohashu.note.biz;

import com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class DetailAfterCommitTest {
    @Test void doesNotInvalidateBeforeCommitAndRegistersNoRollbackInvalidation() {
        var service = new NoteServiceImpl();
        RedisTemplate redis = mock(RedisTemplate.class);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);
        ReflectionTestUtils.setField(service, "rocketMQTemplate", mock(org.apache.rocketmq.spring.core.RocketMQTemplate.class));
        TransactionSynchronizationManager.initSynchronization();
        try {
            ReflectionTestUtils.invokeMethod(service, "invalidateDetailAfterCommit", 1L);
            verifyNoInteractions(redis);
            var callbacks = TransactionSynchronizationManager.getSynchronizations();
            assertEquals(1, callbacks.size());
            callbacks.get(0).afterCompletion(1); // rollback does not invalidate
            verifyNoInteractions(redis);
            callbacks.get(0).afterCommit();
            assertFalse(mockingDetails(redis).getInvocations().isEmpty());
        } finally { TransactionSynchronizationManager.clearSynchronization(); }
    }
}
