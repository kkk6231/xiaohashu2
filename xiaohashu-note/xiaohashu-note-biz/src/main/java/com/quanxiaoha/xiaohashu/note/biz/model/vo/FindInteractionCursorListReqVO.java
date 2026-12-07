package com.quanxiaoha.xiaohashu.note.biz.model.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 点赞、收藏列表连续下拉参数；首次请求不传 cursor。 */
@Data
public class FindInteractionCursorListReqVO {
    @NotNull
    @Min(1)
    @Max(100)
    private Integer pageSize = 10;

    private String cursor;
}
