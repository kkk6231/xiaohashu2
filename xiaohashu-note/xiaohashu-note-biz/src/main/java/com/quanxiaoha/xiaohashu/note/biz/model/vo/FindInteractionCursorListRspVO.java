package com.quanxiaoha.xiaohashu.note.biz.model.vo;

import com.quanxiaoha.framework.common.response.Response;
import lombok.Data;

import java.util.List;

/** 最近互动列表不提供实时精确总数，以 hasMore 表示是否还有下一页。 */
@Data
public class FindInteractionCursorListRspVO extends Response<List<FindInteractionNoteListRspVO>> {
    private long pageSize;
    private boolean hasMore;
    private String nextCursor;

    public static FindInteractionCursorListRspVO success(List<FindInteractionNoteListRspVO> notes,
            long pageSize, boolean hasMore) {
        FindInteractionCursorListRspVO response = new FindInteractionCursorListRspVO();
        response.setSuccess(true);
        response.setData(notes);
        response.setPageSize(pageSize);
        response.setHasMore(hasMore);
        return response;
    }
}
