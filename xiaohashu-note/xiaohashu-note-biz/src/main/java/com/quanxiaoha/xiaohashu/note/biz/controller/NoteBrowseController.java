package com.quanxiaoha.xiaohashu.note.biz.controller;

import com.quanxiaoha.framework.biz.context.holder.LoginUserContextHolder;
import com.quanxiaoha.framework.common.response.Response;
import com.quanxiaoha.xiaohashu.note.biz.domain.dataobject.NoteDO;
import com.quanxiaoha.xiaohashu.note.biz.domain.mapper.NoteBrowseMapper;
import com.quanxiaoha.xiaohashu.note.biz.rpc.UserRpcService;
import com.quanxiaoha.xiaohashu.user.dto.resp.FindUserByIdRspDTO;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/** 前端频道与笔记摘要列表；正文继续由详情接口提供。 */
@RestController
public class NoteBrowseController {
    @Resource private NoteBrowseMapper mapper;
    @Resource private UserRpcService userRpcService;

    public record DiscoverRequest(@PositiveOrZero Long channelId,
                                  @NotNull @Min(1) @Max(100000) Integer pageNo) {}
    public record ProfileRequest(@NotNull @Min(1) @Max(1) Integer type,
                                 @NotNull @Positive Long userId,
                                 @NotNull @Min(1) @Max(100000) Integer pageNo) {}
    public record Card(String id, String title, Long creatorId, Integer type,
                       String cover, String videoUri, String nickname, String avatar,
                       Long likeTotal, boolean liked, boolean countsAvailable) {}

    @PostMapping("/channel/list")
    public Response<?> channels() {
        return Response.success(mapper.channels());
    }

    @PostMapping("/discover/note/list")
    public Response<List<Card>> discover(@Valid @RequestBody DiscoverRequest request) {
        return Response.success(cards(mapper.notes(null, LoginUserContextHolder.getUserId(),
                request.channelId(), (request.pageNo() - 1L) * 10)));
    }

    @PostMapping("/profile/note/list")
    public Response<List<Card>> profile(@Valid @RequestBody ProfileRequest request) {
        return Response.success(cards(mapper.notes(request.userId(), LoginUserContextHolder.getUserId(),
                null, (request.pageNo() - 1L) * 10)));
    }

    private List<Card> cards(List<NoteDO> notes) {
        Map<Long, FindUserByIdRspDTO> users = new HashMap<>();
        return notes.stream().map(note -> {
            FindUserByIdRspDTO user = users.computeIfAbsent(note.getCreatorId(), userRpcService::findById);
            String cover = note.getImgUris() == null ? null : note.getImgUris().split(",", 2)[0];
            return new Card(String.valueOf(note.getId()), note.getTitle(), note.getCreatorId(), note.getType(),
                    cover, note.getVideoUri(), user == null ? null : user.getNickName(),
                    user == null ? null : user.getAvatar(), null, false, false);
        }).toList();
    }
}
