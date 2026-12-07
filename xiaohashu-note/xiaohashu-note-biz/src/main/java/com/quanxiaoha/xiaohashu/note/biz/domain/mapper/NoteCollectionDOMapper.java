package com.quanxiaoha.xiaohashu.note.biz.domain.mapper;

import com.quanxiaoha.xiaohashu.note.biz.model.vo.FindInteractionNoteListRspVO;

import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteCollectionDO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface NoteCollectionDOMapper {
    int deleteByPrimaryKey(Long id);

    int insert(NoteCollectionDO record);

    int insertSelective(NoteCollectionDO record);

    /**
     * 新增笔记收藏记录，若已存在，则更新笔记收藏记录
     * @param noteCollectionDO
     * @return
     */
    int insertOrUpdate(NoteCollectionDO noteCollectionDO);

    NoteCollectionDO selectByPrimaryKey(Long id);

    /**
     * 查询笔记是否被收藏
     * @param userId
     * @param noteId
     * @return
     */
    int selectCountByUserIdAndNoteId(@Param("userId") Long userId, @Param("noteId") Long noteId);

    /**
     * 查询用户已收藏的笔记
     * @param userId
     * @return
     */
    List<NoteCollectionDO> selectByUserId(Long userId);

    /**
     * 查询笔记是否已经被收藏
     * @param userId
     * @param noteId
     * @return
     */
    int selectNoteIsCollected(@Param("userId") Long userId, @Param("noteId") Long noteId);

    /**
     * 查询用户最近收藏的笔记
     * @param userId
     * @param limit
     * @return
     */
    List<NoteCollectionDO> selectCollectedByUserIdAndLimit(@Param("userId") Long userId, @Param("limit")  int limit);

    int updateByPrimaryKeySelective(NoteCollectionDO record);

    int updateByPrimaryKey(NoteCollectionDO record);

    /**
     * 取消点赞
     * @param noteCollectionDO
     * @return
     */
    int update2UnCollectByUserIdAndNoteId(NoteCollectionDO noteCollectionDO);


    /** 统计当前用户仍可访问的有效互动笔记数量。 */
    long countVisibleNotes(@Param("userId") Long userId);

    /** 按互动时间和关系 ID 倒序分页，直接关联笔记信息，避免逐条查询详情。 */
    List<FindInteractionNoteListRspVO> selectVisibleNotesPage(@Param("userId") Long userId,
            @Param("offset") long offset, @Param("limit") int limit);

    /** 历史页排除最近缓存中的笔记。 */
    List<FindInteractionNoteListRspVO> selectVisibleNotesExcludingIds(@Param("userId") Long userId,
            @Param("noteIds") List<Long> noteIds, @Param("offset") long offset, @Param("limit") int limit);

    /** 历史页按上一条收藏关系的位置继续。 */
    List<FindInteractionNoteListRspVO> selectVisibleNotesAfter(@Param("userId") Long userId,
            @Param("noteIds") List<Long> noteIds, @Param("time") java.time.LocalDateTime time,
            @Param("id") Long id, @Param("limit") int limit);
}
