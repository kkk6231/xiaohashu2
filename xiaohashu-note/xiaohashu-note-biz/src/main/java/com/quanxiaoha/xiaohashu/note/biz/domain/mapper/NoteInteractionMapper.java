package com.quanxiaoha.xiaohashu.note.biz.domain.mapper;

import org.apache.ibatis.annotations.Param;

/** 笔记删除时读取互动数量快照。 */
public interface NoteInteractionMapper {
    /** 删除快照与互动落库在同一笔记行锁下串行提交。 */
    com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteDO findNoteForUpdate(@Param("noteId") long noteId);
}
