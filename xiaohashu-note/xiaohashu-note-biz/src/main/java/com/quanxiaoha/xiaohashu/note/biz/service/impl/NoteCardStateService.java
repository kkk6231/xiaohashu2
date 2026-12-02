package com.quanxiaoha.xiaohashu.note.biz.service.impl;

import com.quanxiaoha.xiaohashu.note.biz.rpc.CountRpcService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

/** 在列表可见性过滤之后读取实时互动状态，不写入共享列表缓存。 */
@Service
public class NoteCardStateService {
    @Resource private CountRpcService counts;
    @Resource private NoteInteractionPublisher interactions;

    public record State(Long likeTotal, boolean liked, boolean countsAvailable) {}

    public State find(long noteId, Long viewerId) {
        boolean liked = viewerId != null && interactions.isActive(viewerId, noteId, true);
        try {
            var count = counts.findNote(noteId);
            return new State(count.getLikeTotal(), liked, count.getLikeTotal() != null);
        } catch (RuntimeException unavailable) {
            return new State(null, liked, false);
        }
    }
}
