package com.quanxiaoha.xiaohashu.note.biz.domain.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

public interface NoteInteractionFactSeenMapper {
    @Insert("INSERT IGNORE INTO t_note_interaction_fact_seen(event_id, note_id) VALUES (#{eventId}, #{noteId})")
    int claim(@Param("eventId") String eventId, @Param("noteId") long noteId);
}
