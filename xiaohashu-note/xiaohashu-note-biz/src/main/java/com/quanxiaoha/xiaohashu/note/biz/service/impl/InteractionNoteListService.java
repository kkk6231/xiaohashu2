package com.quanxiaoha.xiaohashu.note.biz.service.impl;

import com.quanxiaoha.framework.common.exception.BizException;
import com.quanxiaoha.xiaohashu.note.biz.constant.RedisKeyConstants;
import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteLikeDO;
import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteCollectionDO;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteLikeDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteCollectionDOMapper;
import com.quanxiaoha.xiaohashu.note.biz.model.vo.FindInteractionCursorListReqVO;
import com.quanxiaoha.xiaohashu.note.biz.model.vo.FindInteractionNoteListRspVO;
import com.quanxiaoha.xiaohashu.note.biz.model.vo.FindInteractionCursorListRspVO;
import com.quanxiaoha.xiaohashu.note.biz.enums.ResponseCodeEnum;
import jakarta.annotation.Resource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Base64;
import java.nio.charset.StandardCharsets;

/** 最近点赞、收藏由 ZSet 承接即时展示，历史互动由事实表读取。 */
@Service
public class InteractionNoteListService {
    private static final long CACHE_SECONDS = 86400;

    @Resource
    private StringRedisTemplate interactionRedisTemplate;
    @Resource
    private NoteLikeDOMapper noteLikeDOMapper;
    @Resource
    private NoteCollectionDOMapper noteCollectionDOMapper;
    @Resource
    private NoteDOMapper noteDOMapper;

    public FindInteractionCursorListRspVO find(Long userId, FindInteractionCursorListReqVO request, boolean like) {
        String key = like ? RedisKeyConstants.buildUserNoteLikeZSetKey(userId)
                : RedisKeyConstants.buildUserNoteCollectZSetKey(userId);
        for (int attempt = 0; attempt < 4; attempt++) {
            ensureInitialized(userId, key, like);
            String version = interactionRedisTemplate.opsForValue().get(key + ":version");
            FindInteractionCursorListRspVO result = findOnce(userId, request, key, version, like);
            String currentVersion = interactionRedisTemplate.opsForValue().get(key + ":version");
            if (java.util.Objects.equals(version, currentVersion) && cacheReady(key)) return result;
        }
        throw new IllegalStateException("最近互动列表并发变化过多，请重试");
    }

    private FindInteractionCursorListRspVO findOnce(Long userId, FindInteractionCursorListReqVO request,
            String key, String version, boolean like) {
        int wanted = request.getPageSize() + 1;
        List<Long> cachedIds = new ArrayList<>();
        List<FindInteractionNoteListRspVO> recent = readRecent(userId, key, cachedIds);
        List<FindInteractionNoteListRspVO> result = new ArrayList<>(wanted);
        String[] cursor = request.getCursor() == null || request.getCursor().isBlank()
                ? null : parseCursor(request.getCursor(), version);
        if (cursor != null && "H".equals(cursor[1])) {
            appendHistoryAfter(userId, key, cachedIds, LocalDateTime.parse(cursor[2]),
                    Long.valueOf(cursor[3]), wanted, result, like);
        } else {
            int start = 0;
            if (cursor != null) {
                Long lastNoteId = Long.valueOf(cursor[2]);
                while (start < recent.size() && !lastNoteId.equals(recent.get(start).getNoteId())) start++;
                if (start == recent.size()) throw new BizException(ResponseCodeEnum.PARAM_NOT_VALID);
                start++;
            }
            result.addAll(recent.subList(start, Math.min(recent.size(), start + wanted)));
            if (result.size() < wanted) {
                appendHistory(userId, key, cachedIds, wanted, result, like);
            }
        }
        boolean hasMore = result.size() > request.getPageSize();
        if (hasMore) result.remove(result.size() - 1);
        FindInteractionCursorListRspVO response = FindInteractionCursorListRspVO.success(result,
                request.getPageSize(), hasMore);
        if (hasMore && !result.isEmpty()) {
            FindInteractionNoteListRspVO last = result.get(result.size() - 1);
            String raw;
            if (last.getInteractionId() != null) {
                raw = (version == null ? "" : version) + "|H|" + last.getInteractionTime()
                        + "|" + last.getInteractionId();
            } else {
                raw = (version == null ? "" : version) + "|R|" + last.getNoteId();
            }
            response.setNextCursor(Base64.getUrlEncoder().withoutPadding().encodeToString(
                    raw.getBytes(StandardCharsets.UTF_8)));
        }
        return response;
    }

    private String[] parseCursor(String encoded, String currentVersion) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            String[] values = raw.split("\\|", -1);
            if (!values[0].equals(currentVersion == null ? "" : currentVersion)
                    || !(values.length == 3 && "R".equals(values[1])
                    || values.length == 4 && "H".equals(values[1]))) {
                throw new IllegalArgumentException("互动列表已变化");
            }
            if ("H".equals(values[1])) {
                LocalDateTime.parse(values[2]);
                Long.parseLong(values[3]);
            } else {
                Long.parseLong(values[2]);
            }
            return values;
        } catch (RuntimeException exception) {
            throw new BizException(ResponseCodeEnum.PARAM_NOT_VALID);
        }
    }

    /** 缓存不存在时补齐最近事实；版本变化说明并发操作发生，重新读取数据库。 */
    private void ensureInitialized(Long userId, String key, boolean like) {
        String readyKey = key + ":ready";
        if (cacheReady(key)) return;
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource("lua/interaction-list-initialize.lua"));
        script.setResultType(Long.class);
        for (int attempt = 0; attempt < 4; attempt++) {
            String version = interactionRedisTemplate.opsForValue().get(key + ":version");
            List<String> args = new ArrayList<>();
            args.add(version == null ? "" : version);
            args.add(String.valueOf(CACHE_SECONDS));
            if (like) {
                List<NoteLikeDO> rows = noteLikeDOMapper.selectLikedByUserIdAndLimit(userId,
                        NoteInteractionPublisher.RECENT_INTERACTION_CACHE_LIMIT);
                for (NoteLikeDO row : rows) addInitializationArgs(args, row.getNoteId(), row.getCreateTime());
            } else {
                List<NoteCollectionDO> rows = noteCollectionDOMapper.selectCollectedByUserIdAndLimit(userId,
                        NoteInteractionPublisher.RECENT_INTERACTION_CACHE_LIMIT);
                for (NoteCollectionDO row : rows) addInitializationArgs(args, row.getNoteId(), row.getCreateTime());
            }
            Long initialized = interactionRedisTemplate.execute(script,
                    List.of(key, key + ":version", readyKey), args.toArray());
            if (Long.valueOf(1).equals(initialized) || cacheReady(key)) {
                return;
            }
        }
        throw new IllegalStateException("最近互动列表并发重建未完成，请重试");
    }

    private void addInitializationArgs(List<String> args, Long noteId, LocalDateTime time) {
        args.add(String.valueOf(noteId));
        args.add(String.valueOf(time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()));
    }

    /** 非空标记与 ZSet 必须同时存在；被单独淘汰时重新构建。 */
    private boolean cacheReady(String key) {
        String marker = interactionRedisTemplate.opsForValue().get(key + ":ready");
        return "empty".equals(marker) || "nonempty".equals(marker)
                && Boolean.TRUE.equals(interactionRedisTemplate.hasKey(key));
    }

    /** 扫描最近 200 条，按可见笔记压缩页面；不能按原始 ZSet 位置直接分页。 */
    private List<FindInteractionNoteListRspVO> readRecent(Long userId, String key, List<Long> ids) {
        Set<ZSetOperations.TypedTuple<String>> entries = interactionRedisTemplate.opsForZSet()
                .reverseRangeWithScores(key, 0, NoteInteractionPublisher.RECENT_INTERACTION_CACHE_LIMIT - 1);
        if (entries == null || entries.isEmpty()) return List.of();
        for (var entry : entries) ids.add(Long.valueOf(entry.getValue()));
        Map<Long, FindInteractionNoteListRspVO> byId = new HashMap<>();
        for (var row : noteDOMapper.selectVisibleNotesByIds(userId, ids)) byId.put(row.getNoteId(), row);
        List<FindInteractionNoteListRspVO> result = new ArrayList<>();
        for (var entry : entries) {
            FindInteractionNoteListRspVO row = byId.get(Long.valueOf(entry.getValue()));
            if (row != null) {
                row.setInteractionTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(entry.getScore().longValue()),
                        ZoneId.systemDefault()));
                result.add(row);
            }
        }
        return result;
    }

    /** 越过缓存边界时排除缓存已有记录，跳过尚未落库的取消操作。 */
    private void appendHistory(Long userId, String key, List<Long> cachedIds, int wanted,
            List<FindInteractionNoteListRspVO> result, boolean like) {
        long sqlOffset = 0;
        while (result.size() < wanted) {
            List<FindInteractionNoteListRspVO> rows = like
                    ? noteLikeDOMapper.selectVisibleNotesExcludingIds(userId, cachedIds, sqlOffset, 100)
                    : noteCollectionDOMapper.selectVisibleNotesExcludingIds(userId, cachedIds, sqlOffset, 100);
            if (rows.isEmpty()) return;
            sqlOffset += rows.size();
            List<String> pendingKeys = new ArrayList<>(rows.size());
            for (var row : rows) pendingKeys.add(key + ":pending:" + row.getNoteId());
            List<String> pending = interactionRedisTemplate.opsForValue().multiGet(pendingKeys);
            for (int i = 0; i < rows.size(); i++) {
                if (pending != null && pending.size() == rows.size()
                        && pending.get(i) != null && pending.get(i).endsWith(":0")) continue;
                result.add(rows.get(i));
                if (result.size() == wanted) break;
            }
            if (rows.size() < 100) return;
        }
    }

    /** 历史区再次翻页走时间和关系 ID 游标，不再扫描 OFFSET。 */
    private void appendHistoryAfter(Long userId, String key, List<Long> cachedIds, LocalDateTime time,
            Long id, int wanted, List<FindInteractionNoteListRspVO> result, boolean like) {
        while (result.size() < wanted) {
            List<FindInteractionNoteListRspVO> rows = like
                    ? noteLikeDOMapper.selectVisibleNotesAfter(userId, cachedIds, time, id, 100)
                    : noteCollectionDOMapper.selectVisibleNotesAfter(userId, cachedIds, time, id, 100);
            if (rows.isEmpty()) return;
            List<String> pendingKeys = new ArrayList<>(rows.size());
            for (var row : rows) pendingKeys.add(key + ":pending:" + row.getNoteId());
            List<String> pending = interactionRedisTemplate.opsForValue().multiGet(pendingKeys);
            for (int i = 0; i < rows.size(); i++) {
                if (pending == null || pending.size() != rows.size() || pending.get(i) == null
                        || !pending.get(i).endsWith(":0")) {
                    result.add(rows.get(i));
                    if (result.size() == wanted) break;
                }
            }
            FindInteractionNoteListRspVO last = rows.get(rows.size() - 1);
            time = last.getInteractionTime();
            id = last.getInteractionId();
            if (rows.size() < 100) return;
        }
    }
}
