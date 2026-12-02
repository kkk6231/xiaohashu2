package com.quanxiaoha.xiaohashu.note.biz.domain.mapper;

import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.ChannelDO;
import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteDO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.ResultMap;
import java.util.List;

public interface NoteBrowseMapper {
    @Select("SELECT id, name FROM t_channel WHERE is_deleted = 0 ORDER BY id")
    List<ChannelDO> channels();

    @Select("""
        <script>
        SELECT n.* FROM t_note n WHERE n.status = 1
        <choose>
          <when test="creatorId != null">
            AND n.creator_id = #{creatorId}
            AND (n.visible = 0 OR n.creator_id = #{viewerId})
          </when>
          <otherwise>AND n.visible = 0</otherwise>
        </choose>
        <if test="channelId != null and channelId != 0">
          AND EXISTS (SELECT 1 FROM t_channel_topic_rel r
                      WHERE r.topic_id = n.topic_id AND r.channel_id = #{channelId})
        </if>
        ORDER BY n.create_time DESC, n.id DESC LIMIT 10 OFFSET #{offset}
        </script>
        """)
    @ResultMap("com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteDOMapper.BaseResultMap")
    List<NoteDO> notes(@Param("creatorId") Long creatorId, @Param("viewerId") Long viewerId,
                       @Param("channelId") Long channelId, @Param("offset") long offset);
}
