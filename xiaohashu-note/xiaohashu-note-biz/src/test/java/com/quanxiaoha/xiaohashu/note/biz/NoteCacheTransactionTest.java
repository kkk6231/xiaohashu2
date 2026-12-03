package com.quanxiaoha.xiaohashu.note.biz;

import com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.data.redis.core.RedisTemplate;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NoteCacheTransactionTest {
    @Test
    void rollbackSkipsInvalidationAndCommitInvalidatesAfterTransaction() {
        var dataSource = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE business_note(id BIGINT PRIMARY KEY)");
        var service = new NoteServiceImpl();
        var redis = mock(RedisTemplate.class);
        var mq = mock(RocketMQTemplate.class);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);
        ReflectionTestUtils.setField(service, "rocketMQTemplate", mq);
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO business_note VALUES(10)");
            ReflectionTestUtils.invokeMethod(service, "invalidateDetailAfterCommit", 10L);
            verifyNoInteractions(redis, mq);
            throw new IllegalStateException("rollback");
        }));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM business_note", Integer.class));
        verifyNoInteractions(redis, mq);
        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO business_note VALUES(10)");
            ReflectionTestUtils.invokeMethod(service, "invalidateDetailAfterCommit", 10L);
            verifyNoInteractions(redis, mq);
        });
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM business_note", Integer.class));
        verify(redis).delete("note:detail:10");
        verify(mq).syncSend(anyString(), any(org.springframework.messaging.Message.class), eq(3000L));
    }
}
